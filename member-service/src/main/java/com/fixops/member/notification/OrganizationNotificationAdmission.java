package com.fixops.member.notification;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_ORGANIZATION_ENABLED",havingValue="true")
class OrganizationNotificationAdmission {
    OrganizationNotificationAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,@Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer){
        if(!messaging||!consumer)throw new IllegalStateException("Organization notification requires messaging and consumer");
    }
    private Binding bind(NotificationEventV4Decoder.Type t){return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true)).to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false)).with(t.route);}
    private NotificationEventHandler handler(NotificationEventV4Decoder.Type t,OrganizationNotificationInbox inbox){return new NotificationEventHandler(){
        public NotificationEventV4Decoder.Type type(){return t;}
        public void handle(NotificationEventV4Decoder.Event e){if(e==null||e.type()!=t)throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");inbox.receive(e);}
    };}
    @Bean Binding organizationRequestedBinding(){return bind(NotificationEventV4Decoder.Type.ORGANIZATION_REQUESTED);}
    @Bean Binding organizationApprovedBinding(){return bind(NotificationEventV4Decoder.Type.ORGANIZATION_APPROVED);}
    @Bean Binding organizationRejectedBinding(){return bind(NotificationEventV4Decoder.Type.ORGANIZATION_REJECTED);}
    @Bean NotificationEventHandler organizationRequestedHandler(OrganizationNotificationInbox i){return handler(NotificationEventV4Decoder.Type.ORGANIZATION_REQUESTED,i);}
    @Bean NotificationEventHandler organizationApprovedHandler(OrganizationNotificationInbox i){return handler(NotificationEventV4Decoder.Type.ORGANIZATION_APPROVED,i);}
    @Bean NotificationEventHandler organizationRejectedHandler(OrganizationNotificationInbox i){return handler(NotificationEventV4Decoder.Type.ORGANIZATION_REJECTED,i);}
}
