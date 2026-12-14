package com.fixops.workorder.notification;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/** Personal booking relay. Keep disabled until the Member binding is verified. */
@org.springframework.stereotype.Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="FIXOPS_V4_BOOKING_PUBLISH_ENABLED",havingValue="true")
public class BookingNotificationPublisher {
    static final String EXCHANGE="fixops.events";
    private final JdbcTemplate db;
    private final RabbitTemplate rabbit;
    public BookingNotificationPublisher(JdbcTemplate db,RabbitTemplate rabbit,
            @Value("${FIXOPS_MESSAGING_ENABLED:false}") boolean messaging,
            @Value("${RABBITMQ_USER:fixops_local}") String user,
            @Value("${RABBITMQ_PASSWORD:}") String password) {
        if(!messaging||user.isBlank()||"guest".equals(user)||password.length()<32)
            throw new IllegalStateException("Booking notification publisher requires messaging and strong RabbitMQ credentials");
        this.db=db;this.rabbit=rabbit;
    }

    @Value("${FIXOPS_V4_HOUSEHOLD_BOOKING_PUBLISH_ENABLED:false}")
    private boolean householdEnabled;

    @Scheduled(fixedDelayString="${FIXOPS_BOOKING_OUTBOX_DELAY_MS:5000}",scheduler="bookingNotificationScheduler")
    public void publishPending() {
        publishTable(false);
        if(householdEnabled)publishTable(true);
    }
    private void publishTable(boolean household) {
        String table=household?"household_booking_notification_outbox":"booking_notification_outbox";
        String scope=household?"requester_occupancy_version,requester_home_location_id":"NULL::bigint AS requester_occupancy_version,NULL::bigint AS requester_home_location_id";
        var events=db.query("""
            SELECT event_id,schedule_id,work_order_id,organization_id,complex_id,location_id,requester_member_id,occurred_at,%s
            FROM %s WHERE published_at IS NULL AND next_attempt_at<=now()
            ORDER BY next_attempt_at,occurred_at,event_id LIMIT 10
            """.formatted(scope,table),(rs,i)->new BookingNotificationPayload.Event(rs.getObject("event_id",UUID.class),rs.getLong("schedule_id"),
                rs.getLong("work_order_id"),rs.getLong("organization_id"),rs.getObject("complex_id",Long.class),rs.getLong("location_id"),rs.getLong("requester_member_id"),
                rs.getTimestamp("occurred_at").toInstant(),rs.getObject("requester_occupancy_version",Long.class),rs.getObject("requester_home_location_id",Long.class)));
        for(var event:events) {
            UUID claim=UUID.randomUUID();
            if(db.update("""
                UPDATE %s SET publish_claim=?,next_attempt_at=now()+interval '60 seconds',
                    attempt_count=attempt_count+1 WHERE event_id=? AND published_at IS NULL AND next_attempt_at<=now()
                """.formatted(table),claim,event.id())!=1)continue;
            try {
                String failure=send(event,claim);
                if(failure==null)db.update("""
                    UPDATE %s SET published_at=now(),publish_claim=NULL,publish_error=NULL
                    WHERE event_id=? AND publish_claim=? AND published_at IS NULL
                    """.formatted(table),event.id(),claim);
                else fail(table,event,claim,failure);
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();fail(table,event,claim,"INTERRUPTED");return;
            } catch(Exception ex) {
                fail(table,event,claim,"PUBLISH_FAILED");
                LoggerFactory.getLogger(getClass()).warn("Booking notification deferred: event={}, type={}",event.id(),ex.getClass().getSimpleName());
            }
        }
    }
    String send(BookingNotificationPayload.Event event,UUID claim) throws Exception {
        var correlation=new CorrelationData(claim.toString());
        rabbit.send(EXCHANGE,event.route(),message(event),correlation);
        var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
        if(correlation.getReturned()!=null)return "UNROUTABLE";
        return confirm.isAck()?null:"BROKER_NACK";
    }
    static Message message(BookingNotificationPayload.Event e) {
        return MessageBuilder.withBody(e.body().getBytes(StandardCharsets.UTF_8))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON).setContentEncoding("UTF-8")
            .setMessageId(e.id().toString()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
    }
    private void fail(String table,BookingNotificationPayload.Event e,UUID claim,String error) {
        db.update("""
            UPDATE %s SET publish_error=?,publish_claim=NULL
            WHERE event_id=? AND publish_claim=? AND published_at IS NULL
            """.formatted(table),error,e.id(),claim);
    }
}
