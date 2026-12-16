package com.fixops.member.notification;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
class NotificationExtraRelayScheduler {
    @Bean("notificationExtraScheduler") ThreadPoolTaskScheduler notificationExtraScheduler(){var s=new ThreadPoolTaskScheduler();s.setPoolSize(2);s.setThreadNamePrefix("notification-extra-relay-");return s;}
}
@Component
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
class NotificationExtraRelay {
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final RestClient ai;
    private final String aiKey;
    private final boolean aiRelay,joinRelay;
    NotificationExtraRelay(JdbcTemplate db,RabbitTemplate rabbit,ObjectMapper json,
        @Value("${AI_SERVICE_URL:http://127.0.0.1:8085}") String url,@Value("${AI_NOTIFICATION_INTERNAL_KEY:}") String key,
        @Value("${FIXOPS_V4_AI_RELAY_ENABLED:false}") boolean aiRelay,@Value("${FIXOPS_V4_JOIN_PUBLISH_ENABLED:false}") boolean joinRelay,
        @Value("${FIXOPS_V4_AI_ENABLED:false}") boolean aiEnabled,@Value("${FIXOPS_V4_JOIN_ENABLED:false}") boolean joinEnabled,
        @Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer){
        if((aiRelay&&(!aiEnabled||key.length()<43||key.startsWith("REPLACE_")))||(aiRelay&&!consumer))throw new IllegalStateException("Notification relay requires admitted consumers and strong keys");
        this.db=db;this.rabbit=rabbit;this.json=json;this.aiKey=key;this.aiRelay=aiRelay;this.joinRelay=false; // Legacy direct-join relay retired.
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(4));ai=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    record AiEvent(UUID eventId,Long resourceId,Long organizationId,Long complexId,Long requesterMemberId,String occurredAt,UUID claimId){}
    record JoinEvent(UUID eventId,long resourceId,long organizationId,long applicant,long reviewer,String decision,Instant time){}
    record Finish(UUID eventId,UUID claimId,String error){}
    private static String id(Long x){if(x==null)return null;if(x<=0)throw new IllegalArgumentException("INVALID_NOTIFICATION_SCOPE");return x.toString();}
    private static Map<String,Object> body(UUID event,NotificationEventV4Decoder.Type type,Instant time,long org,Long complex,long resource,UUID operation,Long actor,Map<String,Object> subject){
        var m=new LinkedHashMap<String,Object>();m.put("schemaVersion",4);m.put("eventId",event.toString());m.put("sourceService",type.source);m.put("eventType",type.name());m.put("occurredAt",time.toString());
        m.put("organizationId",id(org));m.put("complexId",id(complex));m.put("locationId",null);m.put("resourceType",type.resource);m.put("resourceId",id(resource));m.put("operationId",operation==null?null:operation.toString());m.put("actorMemberId",id(actor));m.put("subject",subject);return m;
    }
    private String publish(UUID event,NotificationEventV4Decoder.Type type,Map<String,Object> body){
        try{
            var message=MessageBuilder.withBody(json.writeValueAsBytes(body)).setContentType(MessageProperties.CONTENT_TYPE_JSON).setContentEncoding("UTF-8")
                .setMessageId(event.toString()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
            var correlation=new CorrelationData(UUID.randomUUID().toString());rabbit.send(NotificationMessagingTopology.EVENTS,type.route,message,correlation);
            var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);return correlation.getReturned()!=null?"UNROUTABLE":confirm.isAck()?null:"BROKER_NACK";
        }catch(InterruptedException e){Thread.currentThread().interrupt();return "INTERRUPTED";}
        catch(Exception e){LoggerFactory.getLogger(getClass()).warn("Notification relay deferred: event={}, type={}",event,e.getClass().getSimpleName());return "PUBLISH_FAILED";}
    }
    @Scheduled(fixedDelayString="${FIXOPS_AI_NOTIFICATION_RELAY_DELAY_MS:5000}",scheduler="notificationExtraScheduler")
    public void relayAi(){
        if(!aiRelay)return;
        try {
            var events=ai.post().uri("/internal/notifications/documents/outbox/claim").headers(h->h.setBearerAuth(aiKey)).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(Map.of("limit",5)).retrieve().body(AiEvent[].class);
            if(events==null||events.length>5)throw new IllegalStateException("INVALID_AI_LEASE_RESPONSE");
            for(var e:events){
                var type=NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED;
                var b=body(e.eventId,type,Instant.parse(e.occurredAt),e.organizationId,e.complexId,e.resourceId,e.eventId,null,Map.of("requesterMemberId",id(e.requesterMemberId)));
                String failure=publish(e.eventId,type,b);
                if(Thread.currentThread().isInterrupted())return; // lease timeout retries safely
                ai.post().uri("/internal/notifications/documents/outbox/finish").headers(h->h.setBearerAuth(aiKey)).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(new Finish(e.eventId,e.claimId,failure)).retrieve().toBodilessEntity();
            }
        }catch(RuntimeException ex){LoggerFactory.getLogger(getClass()).warn("AI notification relay deferred: {}",ex.getClass().getSimpleName());}
    }
    @Scheduled(fixedDelayString="${FIXOPS_JOIN_NOTIFICATION_RELAY_DELAY_MS:5000}",scheduler="notificationExtraScheduler")
    public void relayJoin(){
        if(!joinRelay)return;
        var events=db.query("""
          SELECT event_id,join_request_id,organization_id,applicant_member_id,reviewer_member_id,decision,occurred_at FROM member_join_notification_outbox
          WHERE published_at IS NULL AND next_attempt_at<=now() ORDER BY next_attempt_at,occurred_at,event_id LIMIT 5
          """,(r,i)->new JoinEvent(r.getObject(1,UUID.class),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),r.getString(6),r.getTimestamp(7).toInstant()));
        for(var e:events){
            var claim=UUID.randomUUID();if(db.update("UPDATE member_join_notification_outbox SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',attempt_count=attempt_count+1 WHERE event_id=? AND published_at IS NULL AND next_attempt_at<=now()",claim,e.eventId)!=1)continue;
            var type=NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED;
            var b=body(e.eventId,type,e.time,e.organizationId,null,e.resourceId,null,e.reviewer,Map.of("applicantMemberId",id(e.applicant),"decision",e.decision));
            String failure=publish(e.eventId,type,b);
            if(failure==null)db.update("UPDATE member_join_notification_outbox SET published_at=now(),publish_claim=NULL,publish_error=NULL WHERE event_id=? AND publish_claim=? AND published_at IS NULL",e.eventId,claim);
            else db.update("UPDATE member_join_notification_outbox SET publish_claim=NULL,publish_error=? WHERE event_id=? AND publish_claim=? AND published_at IS NULL",failure,e.eventId,claim);
            if(Thread.currentThread().isInterrupted())return;
        }
    }
}
