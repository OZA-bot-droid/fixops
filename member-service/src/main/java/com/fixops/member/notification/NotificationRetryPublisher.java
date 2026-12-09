package com.fixops.member.notification;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
public class NotificationRetryPublisher {
    static final String ATTEMPT="fixops-retry-attempt";
    static final int MAX_RETRIES=3;
    private final RabbitTemplate rabbit;
    public NotificationRetryPublisher(RabbitTemplate rabbit){this.rabbit=rabbit;}

    static int attempt(Message message){
        var props=message.getMessageProperties();
        Object raw=props.getHeaders().get(ATTEMPT);
        boolean initial=NotificationMessagingTopology.EVENTS.equals(props.getReceivedExchange());
        if(initial){
            if(raw!=null)throw new IllegalArgumentException("Unexpected retry header on initial event");
            return 0;
        }
        if(!(raw instanceof Byte||raw instanceof Short||raw instanceof Integer||raw instanceof Long))
            throw new IllegalArgumentException("Invalid retry header");
        long count=((Number)raw).longValue();
        if(count<1||count>MAX_RETRIES)throw new IllegalArgumentException("Invalid retry count");
        return (int)count;
    }

    boolean retry(Message source,int next) throws InterruptedException {
        if(next<1||next>MAX_RETRIES)throw new IllegalArgumentException("Retry limit");
        return publish(source,NotificationMessagingTopology.RETRY,"retry."+next,next,"TRANSIENT_FAILURE");
    }
    boolean dead(Message source,int attempt,String reason) throws InterruptedException {
        return publish(source,NotificationMessagingTopology.DEAD,NotificationMessagingTopology.DEAD_KEY,attempt,reason);
    }
    private boolean publish(Message source,String exchange,String key,int count,String reason) throws InterruptedException {
        // Rebuild properties: never forward broker delivery tags, x-death or arbitrary headers.
        var p=source.getMessageProperties();
        Message copy=MessageBuilder.withClonedBody(source.getBody())
            .setContentType(p.getContentType()).setContentEncoding(p.getContentEncoding())
            .setMessageId(p.getMessageId()).setDeliveryMode(MessageDeliveryMode.PERSISTENT)
            .setHeader(ATTEMPT,count).setHeader("fixops-failure-code",reason).build();
        var correlation=new CorrelationData(UUID.randomUUID().toString());
        try{
            rabbit.send(exchange,key,copy,correlation);
            var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
            return confirm.isAck()&&correlation.getReturned()==null;
        }catch(InterruptedException ex){throw ex;}
        catch(Exception ex){return false;}
    }
}
