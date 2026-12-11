package com.fixops.member.notification;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Admit exactly one reviewed event, without changing the legacy topology. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_ASSET_ENABLED",havingValue="true")
class NotificationV4AssetAdmission {
    NotificationV4AssetAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
        @Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer,
        @Value("${FIXOPS_V4_ASSET_READ_ENABLED:false}") boolean read,
        @Value("${ASSET_NOTIFICATION_INTERNAL_KEY:}") String key) {
        if(!messaging||!consumer||!read||key.length()<43||key.startsWith("REPLACE_"))
            throw new IllegalStateException("V4 asset admission requires messaging, consumer, read ACL and source key");
    }
    @Bean Binding assetNotificationV4Binding() {
        return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true))
            .to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false))
            .with(NotificationEventV4Decoder.Type.ASSET_REGISTERED.route);
    }
    @Bean NotificationEventHandler assetNotificationV4Handler(NotificationV4HandlerPipeline pipeline) {
        return new NotificationEventHandler() {
            @Override public NotificationEventV4Decoder.Type type(){return NotificationEventV4Decoder.Type.ASSET_REGISTERED;}
            @Override public void handle(NotificationEventV4Decoder.Event e) {
                if(e==null||e.type()!=type())throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");
                pipeline.handle(e);
            }
        };
    }
}
