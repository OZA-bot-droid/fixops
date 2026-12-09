package com.fixops.workorder.notification;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
@Configuration
public class NotificationSchedulerConfig {
    @Bean("notificationScheduler")
    public ThreadPoolTaskScheduler notificationScheduler(){
        var scheduler=new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("notification-relay-");
        return scheduler;
    }
}
