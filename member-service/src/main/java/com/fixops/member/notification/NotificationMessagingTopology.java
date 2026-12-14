package com.fixops.member.notification;

import org.springframework.amqp.core.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
public class NotificationMessagingTopology {
    public static final String EVENTS="fixops.events";
    public static final String INBOX="member.notification.queue";
    public static final String RETRY="fixops.notification.retry";
    public static final String DEAD="fixops.notification.dead";
    public static final String DEAD_QUEUE="member.notification.dlq";
    public static final String RETURN="member.notification.return";
    public static final String RETURN_KEY="notification.return";
    public static final String DEAD_KEY="notification.dead";
    public static final List<String> ROUTES=List.of("workorder.reported","workorder.assigned","workorder.completed");
    // Candidate routes are intentionally not declared by the live topology bean.
    public static final List<String> V4_CANDIDATE_ROUTES=List.of(
        "notification.v4.member.organization-requested",
        "notification.v4.member.organization-approved",
        "notification.v4.member.organization-rejected",
        "notification.v4.member.join-decided",
        "notification.v4.asset.registered",
        "notification.v4.inventory.requested",
        "notification.v4.inventory.request-decided",
        "notification.v4.workorder.booking-confirmed",
        "notification.v4.ai.document-indexed");
    public static final List<Integer> DELAYS=List.of(10000,30000,60000);

    // Pure declaration builder for contract tests; never registered as a bean.
    // Runtime admission requires a compatible consumer and per-event authorization.
    static List<Binding> candidateV4Bindings(Queue inbox,TopicExchange events){
        if(!INBOX.equals(inbox.getName())||!EVENTS.equals(events.getName()))
            throw new IllegalArgumentException("Unexpected notification topology");
        return V4_CANDIDATE_ROUTES.stream().map(route->BindingBuilder.bind(inbox).to(events).with(route)).toList();
    }

    @Bean
    Declarables notificationTopology(){
        var all=new ArrayList<Declarable>();
        var events=new TopicExchange(EVENTS,true,false);
        var retry=new DirectExchange(RETRY,true,false);
        var dead=new DirectExchange(DEAD,true,false);
        var back=new DirectExchange(RETURN,true,false);
        var inbox=QueueBuilder.durable(INBOX).withArgument("x-queue-type","classic")
            .deadLetterExchange(DEAD).deadLetterRoutingKey(DEAD_KEY).build();
        var dlq=QueueBuilder.durable(DEAD_QUEUE).withArgument("x-queue-type","classic").build();
        all.addAll(List.of(events,retry,dead,back,inbox,dlq));
        for(String route:ROUTES) all.add(BindingBuilder.bind(inbox).to(events).with(route));
        all.add(BindingBuilder.bind(inbox).to(back).with(RETURN_KEY));
        all.add(BindingBuilder.bind(dlq).to(dead).with(DEAD_KEY));
        for(int i=0;i<DELAYS.size();i++){
            String key="retry."+(i+1);
            var q=QueueBuilder.durable("member.notification."+key).withArgument("x-queue-type","classic")
                .ttl(DELAYS.get(i)).deadLetterExchange(RETURN).deadLetterRoutingKey(RETURN_KEY).build();
            all.add(q);
            all.add(BindingBuilder.bind(q).to(retry).with(key));
        }
        return new Declarables(all);
    }
}
