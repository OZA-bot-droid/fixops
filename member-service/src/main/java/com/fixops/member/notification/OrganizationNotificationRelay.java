package com.fixops.member.notification;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
@Component
@ConditionalOnProperty(name="FIXOPS_V4_ORGANIZATION_PUBLISH_ENABLED",havingValue="true")
class OrganizationNotificationRelay {
    private final JdbcTemplate db;private final RabbitTemplate rabbit;private final ObjectMapper json;
    OrganizationNotificationRelay(JdbcTemplate db,RabbitTemplate rabbit,ObjectMapper json,
        @Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,@Value("${FIXOPS_NOTIFICATION_CONSUMER_ENABLED:false}") boolean consumer,
        @Value("${FIXOPS_V4_ORGANIZATION_ENABLED:false}") boolean enabled){
        if(!messaging||!consumer||!enabled)throw new IllegalStateException("Organization relay requires admitted consumer");
        this.db=db;this.rabbit=rabbit;this.json=json;
    }
    record Event(UUID id,long org,long actor,NotificationEventV4Decoder.Type type,Instant time){}
    static Map<String,Object> envelope(Event e){
        var m=new LinkedHashMap<String,Object>();m.put("schemaVersion",4);m.put("eventId",e.id.toString());m.put("sourceService",e.type.source);m.put("eventType",e.type.name());m.put("occurredAt",e.time.toString());m.put("organizationId",Long.toString(e.org));m.put("complexId",null);m.put("locationId",null);m.put("resourceType",e.type.resource);m.put("resourceId",Long.toString(e.org));m.put("operationId",null);m.put("actorMemberId",Long.toString(e.actor));m.put("subject",Map.of());return m;
    }
    @Scheduled(fixedDelayString="${FIXOPS_ORGANIZATION_NOTIFICATION_RELAY_DELAY_MS:5000}",scheduler="notificationExtraScheduler")
    public void relay(){
        var rows=db.query("SELECT event_id,organization_id,actor_member_id,event_type,occurred_at FROM organization_notification_outbox WHERE published_at IS NULL AND next_attempt_at<=now() ORDER BY next_attempt_at,occurred_at,event_id LIMIT 5",
            (r,i)->new Event(r.getObject(1,UUID.class),r.getLong(2),r.getLong(3),NotificationEventV4Decoder.Type.valueOf(r.getString(4)),r.getTimestamp(5).toInstant()));
        for(var e:rows){
            UUID claim=UUID.randomUUID();if(db.update("UPDATE organization_notification_outbox SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',attempt_count=attempt_count+1 WHERE event_id=? AND published_at IS NULL AND next_attempt_at<=now()",claim,e.id)!=1)continue;
            String error=send(e,claim);
            if(error==null)db.update("UPDATE organization_notification_outbox SET published_at=now(),publish_claim=NULL,publish_error=NULL WHERE event_id=? AND publish_claim=? AND published_at IS NULL",e.id,claim);
            else db.update("UPDATE organization_notification_outbox SET publish_claim=NULL,publish_error=? WHERE event_id=? AND publish_claim=? AND published_at IS NULL",error,e.id,claim);
            if(Thread.currentThread().isInterrupted())return;
        }
    }
    private String send(Event e,UUID claim){
        try{
            var msg=MessageBuilder.withBody(json.writeValueAsBytes(envelope(e))).setContentType(MessageProperties.CONTENT_TYPE_JSON).setContentEncoding("UTF-8").setMessageId(e.id.toString()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
            var c=new CorrelationData(claim.toString());rabbit.send(NotificationMessagingTopology.EVENTS,e.type.route,msg,c);
            var confirm=c.getFuture().get(5,TimeUnit.SECONDS);return c.getReturned()!=null?"UNROUTABLE":confirm.isAck()?null:"BROKER_NACK";
        }catch(InterruptedException ex){Thread.currentThread().interrupt();return "INTERRUPTED";}
        catch(Exception ex){LoggerFactory.getLogger(getClass()).warn("Organization notification deferred: event={}, type={}",e.id,ex.getClass().getSimpleName());return "PUBLISH_FAILED";}
    }
}
