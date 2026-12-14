package com.fixops.member.notification;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_JOIN_ENABLED",havingValue="true")
class NotificationV4JoinAdmission {
    NotificationV4JoinAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,@Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer){
        if(!messaging||!consumer)throw new IllegalStateException("Join notification requires messaging and consumer");
    }
    @Bean Binding joinNotificationV4Binding(){return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true))
        .to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false)).with(NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED.route);}
    @Bean NotificationEventHandler joinNotificationV4Handler(NotificationV4JoinInbox inbox){
        return new NotificationEventHandler(){
            public NotificationEventV4Decoder.Type type(){return NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED;}
            public void handle(NotificationEventV4Decoder.Event e){if(e==null||e.type()!=type())throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");inbox.receive(e);}
        };
    }
}
