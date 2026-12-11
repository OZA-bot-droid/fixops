package com.fixops.member.service;

import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.transaction.event.*;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import jakarta.annotation.PreDestroy;

/** Optional best-effort wake-up only. The committed DB queue is authoritative. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
public class HouseholdBatchRabbitWake {
    static final String QUEUE="member.household.batch.wake";
    private final RabbitTemplate rabbit;
    private final HouseholdBatchWorker worker;
    @Value("${FIXOPS_HOUSEHOLD_BATCH_WAKE_ENABLED:false}") private boolean enabled;
    private final java.util.concurrent.ThreadPoolExecutor publisher=new java.util.concurrent.ThreadPoolExecutor(1,1,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(16),new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    @PreDestroy void stop(){publisher.shutdownNow();}
    public HouseholdBatchRabbitWake(RabbitTemplate rabbit,HouseholdBatchWorker worker){this.rabbit=rabbit;this.worker=worker;}
    @Bean Queue householdBatchWakeQueue(){return QueueBuilder.durable(QUEUE).withArgument("x-queue-type","classic").ttl(60000).maxLength(1000).build();}
    @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
    public void queued(HouseholdBatchService.Queued event){
        // Failure is harmless: scheduled worker discovers committed jobs without RabbitMQ.
        if(!enabled)return;
        publisher.execute(()->{try{rabbit.convertAndSend("",QUEUE,event.jobId().toString());}
        catch(RuntimeException ex){LoggerFactory.getLogger(getClass()).warn("Household batch wake unavailable: {}",ex.getClass().getSimpleName());}});
    }
    @RabbitListener(queues=QUEUE,ackMode="MANUAL",autoStartup="${FIXOPS_HOUSEHOLD_BATCH_WAKE_ENABLED:false}")
    public void receive(Message message,Channel channel)throws IOException{
        long tag=message.getMessageProperties().getDeliveryTag();
        try{
            if(message.getBody().length!=36)throw new IllegalArgumentException();
            UUID.fromString(new String(message.getBody(),StandardCharsets.US_ASCII));
        }catch(IllegalArgumentException invalid){channel.basicReject(tag,false);return;}
        // ACK wake-up immediately; no business state depends on this message.
        channel.basicAck(tag,false);worker.drain();
    }
}
