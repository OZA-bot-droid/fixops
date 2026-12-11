package com.fixops.member.notification;
import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_INVENTORY_ENABLED",havingValue="true")
class NotificationV4InventoryAdmission {
    NotificationV4InventoryAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
        @Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer,
        @Value("${INVENTORY_NOTIFICATION_INTERNAL_KEY:}") String key,
        @Value("${INVENTORY_AUTHZ_KEY:}") String authz){
        if(!messaging||!consumer||key.length()<43||authz.length()<43||key.startsWith("REPLACE_")||authz.startsWith("REPLACE_"))throw new IllegalStateException("Inventory notification admission requires consumer and strong source keys");
    }
    private Binding binding(NotificationEventV4Decoder.Type type){return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true)).to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false)).with(type.route);}
    private NotificationEventHandler handler(NotificationEventV4Decoder.Type type,NotificationV4HandlerPipeline pipeline){return new NotificationEventHandler(){
        public NotificationEventV4Decoder.Type type(){return type;}
        public void handle(NotificationEventV4Decoder.Event e){if(e==null||e.type()!=type)throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");pipeline.handle(e);}
    };}
    @Bean Binding inventoryRequestedBinding(){return binding(NotificationEventV4Decoder.Type.INVENTORY_REQUESTED);}
    @Bean Binding inventoryDecidedBinding(){return binding(NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED);}
    @Bean NotificationEventHandler inventoryRequestedHandler(NotificationV4HandlerPipeline p){return handler(NotificationEventV4Decoder.Type.INVENTORY_REQUESTED,p);}
    @Bean NotificationEventHandler inventoryDecidedHandler(NotificationV4HandlerPipeline p){return handler(NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED,p);}
}
