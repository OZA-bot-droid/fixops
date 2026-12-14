package com.fixops.member.notification;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_AI_ENABLED",havingValue="true")
class NotificationV4AiAdmission {
    NotificationV4AiAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
        @Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer,
        @Value("${AI_NOTIFICATION_INTERNAL_KEY:}") String key){
        if(!messaging||!consumer||key.length()<43||key.startsWith("REPLACE_"))throw new IllegalStateException("AI notification admission requires messaging, consumer and source key");
    }
    @Bean Binding aiNotificationV4Binding(){return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true))
        .to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false)).with(NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED.route);}
    @Bean NotificationEventHandler aiNotificationV4Handler(NotificationV4HandlerPipeline pipeline){
        return new NotificationEventHandler(){
            public NotificationEventV4Decoder.Type type(){return NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED;}
            public void handle(NotificationEventV4Decoder.Event e){if(e==null||e.type()!=type())throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");pipeline.handle(e);}
        };
    }
}
