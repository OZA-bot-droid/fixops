package com.fixops.workorder.notification;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_V4_BOOKING_PUBLISH_ENABLED",havingValue="true")
class BookingNotificationSchedulerConfig {
    @Bean("bookingNotificationScheduler")
    ThreadPoolTaskScheduler bookingNotificationScheduler(){
        var s=new ThreadPoolTaskScheduler();s.setPoolSize(1);s.setThreadNamePrefix("booking-notification-relay-");return s;
    }
}
