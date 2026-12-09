package com.fixops.workorder.notification;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;

@Component
@ConditionalOnProperty(name="FIXOPS_MESSAGING_ENABLED",havingValue="true")
public class NotificationOutboxPublisher {
    static final String EXCHANGE="fixops.events";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    public NotificationOutboxPublisher(JdbcTemplate db,RabbitTemplate rabbit,ObjectMapper json){
        this.db=db;this.rabbit=rabbit;this.json=json;
    }

    @Scheduled(fixedDelayString="5000",scheduler="notificationScheduler")
    public void publishPending(){
        // Admit complete authoritative V3 scopes; historical incomplete rows remain parked.
        var events=db.query("""
            SELECT * FROM notification_event_outbox
            WHERE delivered_at IS NULL AND published_at IS NULL
              AND ((reporter_occupancy_version IS NULL AND reporter_home_location_id IS NULL)
                OR (reporter_occupancy_version > 0 AND reporter_home_location_id > 0 AND complex_id > 0)) AND next_attempt_at<=now()
            ORDER BY occurred_at,event_id LIMIT 10
            """,(rs,i)->new NotificationEvent(rs.getObject("event_id",UUID.class),rs.getObject("report_id",Long.class),
                rs.getObject("work_order_id",Long.class),rs.getLong("organization_id"),
                rs.getObject("complex_id",Long.class),rs.getLong("location_id"),rs.getLong("reporter_member_id"),
                rs.getObject("reporter_occupancy_version",Long.class),rs.getString("event_type"),
                rs.getTimestamp("occurred_at").toInstant(),rs.getObject("assignment_history_id",Long.class),rs.getObject("assigned_technician_id",Long.class),rs.getObject("reporter_home_location_id",Long.class)));
        for(var event:events){
            UUID claim=UUID.randomUUID();
            int claimed=db.update("""
                UPDATE notification_event_outbox
                SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',attempt_count=attempt_count+1
                WHERE event_id=? AND delivered_at IS NULL AND published_at IS NULL
                  AND ((reporter_occupancy_version IS NULL AND reporter_home_location_id IS NULL)
                OR (reporter_occupancy_version > 0 AND reporter_home_location_id > 0 AND complex_id > 0)) AND next_attempt_at<=now()
                """,claim,event.eventId());
            if(claimed!=1)continue;
            try{
                String failure=send(event,claim);
                if(failure==null){
                    db.update("""
                        UPDATE notification_event_outbox SET published_at=now(),publish_claim=NULL,publish_error=NULL
                        WHERE event_id=? AND publish_claim=? AND published_at IS NULL
                        """,event.eventId(),claim);
                }else recordFailure(event,claim,failure);
            }catch(InterruptedException ex){
                Thread.currentThread().interrupt();
                recordFailure(event,claim,"INTERRUPTED");
                return;
            }catch(Exception ex){
                recordFailure(event,claim,"PUBLISH_FAILED");
                LoggerFactory.getLogger(getClass()).warn("Notification publish deferred: event={}, type={}",event.eventId(),ex.getClass().getSimpleName());
            }
        }
    }
    String send(NotificationEvent event,UUID claim) throws Exception {
        Message msg=MessageBuilder.withBody(json.writeValueAsBytes(event.payload()))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON)
            .setContentEncoding("UTF-8").setMessageId(event.eventId().toString())
            .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
        // Unique correlation per attempt; immutable event UUID remains in payload/message ID.
        var correlation=new CorrelationData(claim.toString());
        rabbit.send(EXCHANGE,event.route(),msg,correlation);
        var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
        if(correlation.getReturned()!=null)return "UNROUTABLE";
        return confirm.isAck()?null:"BROKER_NACK";
    }
    private void recordFailure(NotificationEvent event,UUID claim,String error){
        db.update("""
            UPDATE notification_event_outbox SET publish_error=?,publish_claim=NULL
            WHERE event_id=? AND publish_claim=? AND published_at IS NULL
            """,error,event.eventId(),claim);
    }
}
