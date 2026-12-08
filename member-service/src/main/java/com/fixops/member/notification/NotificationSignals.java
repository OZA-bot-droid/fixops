package com.fixops.member.notification;

import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Configuration
public class NotificationSignals {
    public static final String CHANNEL="fixops:notification:changed:v1";
    private static final Logger log=LoggerFactory.getLogger(NotificationSignals.class);
    public record Changed(long memberId) {
        public Changed { if(memberId<=0)throw new IllegalArgumentException(); }
    }
    @Bean NotificationWaitRegistry notificationWaitRegistry(){return new NotificationWaitRegistry(200,4);}
    @Bean RedisMessageListenerContainer notificationListener(RedisConnectionFactory factory, NotificationWaitRegistry registry){
        var listener=new RedisMessageListenerContainer();
        listener.setConnectionFactory(factory);
        listener.setErrorHandler(error->log.warn("Notification listener failed: {}",error.getClass().getSimpleName()));
        listener.addMessageListener((message, pattern)->{
            byte[] body=message.getBody();
            if(body.length<1||body.length>19)return;
            try {
                String value=new String(body,StandardCharsets.US_ASCII);
                if(!value.matches("[1-9][0-9]{0,18}"))return;
                registry.signal(Long.parseLong(value));
            } catch(NumberFormatException ignored) { /* invalid signal */ }
        },new ChannelTopic(CHANNEL));
        return listener;
    }
    @Bean Publisher notificationPublisher(StringRedisTemplate redis){return new Publisher(redis);}
    public static class Publisher {
        private final StringRedisTemplate redis;
        public Publisher(StringRedisTemplate redis){this.redis=redis;}
        @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
        public void afterCommit(Changed event){
            try { redis.convertAndSend(CHANNEL,Long.toString(event.memberId())); }
            catch(RuntimeException ex){log.warn("Notification signal failed: {}",ex.getClass().getSimpleName());}
        }
    }
}
