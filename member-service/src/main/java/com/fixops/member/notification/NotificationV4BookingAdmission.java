package com.fixops.member.notification;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Exact route admission. Personal booking only; the household gate stays closed. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_BOOKING_ENABLED",havingValue="true")
class NotificationV4BookingAdmission {
    NotificationV4BookingAdmission(@Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
        @Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer,
        @Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key,
        @Value("${WORKORDER_AUTHZ_KEY:}") String authz) {
        if(!messaging||!consumer||!strong(key)||!strong(authz))
            throw new IllegalStateException("Booking notification admission requires consumer and strong source keys");
    }
    private static boolean strong(String s){return s!=null&&s.length()>=43&&!s.startsWith("REPLACE_")&&!s.isBlank();}
    @Bean Binding bookingNotificationV4Binding(){
        return BindingBuilder.bind(new Queue(NotificationMessagingTopology.INBOX,true))
            .to(new TopicExchange(NotificationMessagingTopology.EVENTS,true,false))
            .with(NotificationEventV4Decoder.Type.BOOKING_CONFIRMED.route);
    }
    @Value("${FIXOPS_V4_HOUSEHOLD_BOOKING_ENABLED:false}")
    private boolean householdEnabled;
    @Bean NotificationEventHandler bookingNotificationV4Handler(NotificationV4HandlerPipeline p){
        return new NotificationEventHandler(){
            public NotificationEventV4Decoder.Type type(){return NotificationEventV4Decoder.Type.BOOKING_CONFIRMED;}
            public void handle(NotificationEventV4Decoder.Event e){
                if(e==null||e.type()!=type())throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");
                if(e.subject() instanceof NotificationEventV4Decoder.Booking b&&b.occupancyVersion()!=null&&!householdEnabled)
                    throw new IllegalArgumentException("V4_HOUSEHOLD_NOT_ADMITTED");
                p.handle(e);
            }
        };
    }
}
