package com.fixops.member.notification;

import com.fixops.member.service.NotificationIngressService;
import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;

@Component
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
public class NotificationEventConsumer {
    private final NotificationIngressService ingress;
    private final ObjectMapper json;
    private final NotificationRetryPublisher retries;
    public NotificationEventConsumer(NotificationIngressService ingress,ObjectMapper json,NotificationRetryPublisher retries){
        this.ingress=ingress;this.json=json;this.retries=retries;
    }
    // Independently gated until retry, DLQ and actual broker tests are ready.
    @RabbitListener(queues=NotificationMessagingTopology.INBOX,autoStartup="${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}")
    public void receive(Message message,Channel channel) throws IOException {
        long tag=message.getMessageProperties().getDeliveryTag();
        final NotificationIngressService.Event event;
        final int attempt;
        try{
            event=NotificationEventDecoder.decode(json,message);
            attempt=NotificationRetryPublisher.attempt(message);
        }catch(IllegalArgumentException invalid){
            // Oversized payloads are rejected by broker DLX rather than copied in the application.
            if(message.getBody().length>16384){channel.basicReject(tag,false);return;}
            transfer(message,channel,tag,0,"INVALID_EVENT",false);
            return;
        }
        final String disposition;
        try{disposition=ingress.receiveBroker(event);}
        catch(RuntimeException failure){
            // Data integrity failures are permanent; transient DB and transaction failures retry.
            boolean retryable=failure instanceof org.springframework.dao.TransientDataAccessException
                || failure instanceof org.springframework.dao.RecoverableDataAccessException
                || failure instanceof org.springframework.dao.DataAccessResourceFailureException
                || failure instanceof org.springframework.transaction.CannotCreateTransactionException
                || failure instanceof org.springframework.transaction.TransactionSystemException;
            transfer(message,channel,tag,attempt,retryable?"TRANSIENT_FAILURE":"PROCESSING_FAILURE",retryable);
            return;
        }
        // Transactional service proxy has committed before acknowledgment.
        if("ACCEPTED".equals(disposition))channel.basicAck(tag,false);
        else transfer(message,channel,tag,attempt,"UNSUPPORTED_DISPOSITION",false);
    }

    private void transfer(Message message,Channel channel,long tag,int attempt,String reason,boolean retryable) throws IOException {
        boolean confirmed;
        try{
            confirmed=retryable&&attempt<NotificationRetryPublisher.MAX_RETRIES
                ? retries.retry(message,attempt+1)
                : retries.dead(message,attempt,retryable?"RETRY_EXHAUSTED":reason);
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();
            channel.basicNack(tag,false,true);
            return;
        }catch(RuntimeException ex){confirmed=false;}
        if(confirmed){channel.basicAck(tag,false);return;}
        // Transfer failed or is ambiguous. Never ACK the original. Brief bounded delay avoids
        // immediate tight requeue loops; duplicates remain possible and receipt-deduplicated.
        try{Thread.sleep(1000);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
        channel.basicNack(tag,false,true);
    }
}
