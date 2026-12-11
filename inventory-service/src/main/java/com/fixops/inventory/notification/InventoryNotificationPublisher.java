package com.fixops.inventory.notification;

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
@ConditionalOnProperty(name="FIXOPS_V4_INVENTORY_PUBLISH_ENABLED",havingValue="true")
public class InventoryNotificationPublisher {
    static final String EXCHANGE="fixops.events";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    public InventoryNotificationPublisher(JdbcTemplate db,RabbitTemplate rabbit,
            @Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
            @Value("${RABBITMQ_USER:fixops_local}") String user,
            @Value("${RABBITMQ_PASSWORD:}") String password) {
        if(!messaging||user.isBlank()||"guest".equals(user)||password.length()<32)
            throw new IllegalStateException("Inventory notification publisher requires messaging and strong RabbitMQ credentials");
        this.db=db;this.rabbit=rabbit;
        throw new IllegalStateException("Inventory notification publishing is staged: Member admission and read ACL are not yet implemented");
    }

    @Scheduled(fixedDelayString="${FIXOPS_INVENTORY_OUTBOX_DELAY_MS:5000}")
    public void publishPending() {
        var events=db.query("""
            SELECT event_id,request_id,organization_id,requester_member_id,actor_member_id,event_type,decision,occurred_at
            FROM inventory_notification_outbox WHERE published_at IS NULL AND next_attempt_at<=now()
            ORDER BY next_attempt_at,occurred_at,event_id LIMIT 10
            """,(rs,i)->new InventoryNotificationPayload.Event(rs.getObject("event_id",UUID.class),rs.getLong("request_id"),
                rs.getLong("organization_id"),rs.getLong("requester_member_id"),rs.getLong("actor_member_id"),rs.getString("event_type"),rs.getString("decision"),
                rs.getTimestamp("occurred_at").toInstant()));
        for(var event:events) {
            UUID claim=UUID.randomUUID();
            if(db.update("""
                UPDATE inventory_notification_outbox SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',
                    attempt_count=attempt_count+1 WHERE event_id=? AND published_at IS NULL AND next_attempt_at<=now()
                """,claim,event.id())!=1)continue;
            try {
                String failure=send(event,claim);
                if(failure==null)db.update("""
                    UPDATE inventory_notification_outbox SET published_at=now(),publish_claim=NULL,publish_error=NULL
                    WHERE event_id=? AND publish_claim=? AND published_at IS NULL
                    """,event.id(),claim);
                else fail(event,claim,failure);
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();fail(event,claim,"INTERRUPTED");return;
            } catch(Exception ex) {
                fail(event,claim,"PUBLISH_FAILED");
                LoggerFactory.getLogger(getClass()).warn("Inventory notification deferred: event={}, type={}",event.id(),ex.getClass().getSimpleName());
            }
        }
    }
    String send(InventoryNotificationPayload.Event event,UUID claim) throws Exception {
        var correlation=new CorrelationData(claim.toString());
        rabbit.send(EXCHANGE,event.route(),message(event),correlation);
        var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
        if(correlation.getReturned()!=null)return "UNROUTABLE";
        return confirm.isAck()?null:"BROKER_NACK";
    }
    static Message message(InventoryNotificationPayload.Event e) {
        return MessageBuilder.withBody(e.body().getBytes(StandardCharsets.UTF_8))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON).setContentEncoding("UTF-8")
            .setMessageId(e.id().toString()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
    }
    private void fail(InventoryNotificationPayload.Event e,UUID claim,String error) {
        db.update("""
            UPDATE inventory_notification_outbox SET publish_error=?,publish_claim=NULL
            WHERE event_id=? AND publish_claim=? AND published_at IS NULL
            """,error,e.id(),claim);
    }
}
