package com.fixops.asset.notification;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="FIXOPS_V4_ASSET_ENABLED",havingValue="true")
public class AssetNotificationPublisher {
    static final String EXCHANGE="fixops.events", ROUTE="notification.v4.asset.registered";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    public AssetNotificationPublisher(JdbcTemplate db,RabbitTemplate rabbit,
            @Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
            @Value("${RABBITMQ_USER:fixops_local}") String user,
            @Value("${RABBITMQ_PASSWORD:}") String password) {
        if(!messaging||user.isBlank()||"guest".equals(user)||password.length()<32)
            throw new IllegalStateException("Asset notification publisher requires messaging and strong RabbitMQ credentials");
        this.db=db;this.rabbit=rabbit;
    }
    record Event(UUID id,long asset,long organization,Long complex,long location,Instant occurredAt) {}
    @Scheduled(fixedDelayString="${FIXOPS_ASSET_OUTBOX_DELAY_MS:5000}")
    public void publishPending() {
        var events=db.query("""
            SELECT event_id,asset_id,organization_id,complex_id,location_id,occurred_at
            FROM asset_notification_outbox WHERE published_at IS NULL AND next_attempt_at<=now()
            ORDER BY next_attempt_at,occurred_at,event_id LIMIT 10
            """,(rs,i)->new Event(rs.getObject("event_id",UUID.class),rs.getLong("asset_id"),
                rs.getLong("organization_id"),rs.getObject("complex_id",Long.class),rs.getLong("location_id"),
                rs.getTimestamp("occurred_at").toInstant()));
        for(var event:events) {
            UUID claim=UUID.randomUUID();
            if(db.update("""
                UPDATE asset_notification_outbox SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',
                    attempt_count=attempt_count+1 WHERE event_id=? AND published_at IS NULL AND next_attempt_at<=now()
                """,claim,event.id())!=1)continue;
            try {
                String failure=send(event,claim);
                if(failure==null)db.update("""
                    UPDATE asset_notification_outbox SET published_at=now(),publish_claim=NULL,publish_error=NULL
                    WHERE event_id=? AND publish_claim=? AND published_at IS NULL
                    """,event.id(),claim);
                else fail(event,claim,failure);
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();fail(event,claim,"INTERRUPTED");return;
            } catch(Exception ex) {
                fail(event,claim,"PUBLISH_FAILED");
                LoggerFactory.getLogger(getClass()).warn("Asset notification deferred: event={}, type={}",event.id(),ex.getClass().getSimpleName());
            }
        }
    }
    String send(Event event,UUID claim) throws Exception {
        var correlation=new CorrelationData(claim.toString());
        rabbit.send(EXCHANGE,ROUTE,message(event),correlation);
        var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
        if(correlation.getReturned()!=null)return "UNROUTABLE";
        return confirm.isAck()?null:"BROKER_NACK";
    }
    // All interpolated values are typed numbers, UUIDs and UTC Instant; no free-form text.
    static Message message(Event e) {
        String body="""
            {"schemaVersion":4,"eventId":"%s","sourceService":"ASSET","eventType":"ASSET_REGISTERED",            "occurredAt":"%s","organizationId":"%s","complexId":%s,"locationId":"%s",            "resourceType":"ASSET","resourceId":"%s","operationId":null,"actorMemberId":null,"subject":{}}
            """.formatted(e.id(),e.occurredAt(),e.organization(),e.complex()==null?"null":"\""+e.complex()+"\"",e.location(),e.asset());
        return MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON).setContentEncoding("UTF-8")
            .setMessageId(e.id().toString()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
    }
    private void fail(Event e,UUID claim,String error) {
        db.update("""
            UPDATE asset_notification_outbox SET publish_error=?,publish_claim=NULL
            WHERE event_id=? AND publish_claim=? AND published_at IS NULL
            """,error,e.id(),claim);
    }
}
