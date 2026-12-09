package com.fixops.workorder.notification;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class NotificationOutboxPublisherTest {
    private final RabbitTemplate rabbit=mock(RabbitTemplate.class);
    private final ObjectMapper json=new ObjectMapper();
    private final NotificationOutboxPublisher publisher=new NotificationOutboxPublisher(mock(JdbcTemplate.class),rabbit,json);
    private final NotificationEvent event=new NotificationEvent(UUID.randomUUID(),1L,null,2L,3L,4L,5L,null,"WORK_ORDER_REPORTED",Instant.parse("2026-12-08T00:00:00Z"));

    @Test void persistentJsonAndPositiveConfirm() throws Exception {
        doAnswer(inv->{
            Message msg=inv.getArgument(2);
            assertEquals(event.eventId().toString(),msg.getMessageProperties().getMessageId());
            assertEquals(MessageDeliveryMode.PERSISTENT,msg.getMessageProperties().getDeliveryMode());
            var body=json.readTree(msg.getBody());
            assertEquals(1,body.get("schemaVersion").asInt());
            assertTrue(body.get("reporterOccupancyVersion").isNull());
            assertEquals(event.eventId().toString(),body.get("eventId").asText());
            CorrelationData c=inv.getArgument(3);
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(eq("fixops.events"),eq("workorder.reported"),any(Message.class),any(CorrelationData.class));
        assertNull(publisher.send(event,UUID.randomUUID()));
    }
    @Test void nackDoesNotCountAsSuccess() throws Exception {
        doAnswer(inv->{
            CorrelationData c=inv.getArgument(3);
            c.getFuture().complete(new CorrelationData.Confirm(false,"test"));
            return null;
        }).when(rabbit).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        assertEquals("BROKER_NACK",publisher.send(event,UUID.randomUUID()));
    }
    @Test void returnedMessageDoesNotCountAsSuccess() throws Exception {
        doAnswer(inv->{
            CorrelationData c=inv.getArgument(3);
            c.setReturned(new ReturnedMessage(inv.getArgument(2),312,"NO_ROUTE","fixops.events","workorder.reported"));
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        assertEquals("UNROUTABLE",publisher.send(event,UUID.randomUUID()));
    }
    @Test void householdV3PreservesHomeAndTarget() throws Exception {
        var household=new NotificationEvent(UUID.randomUUID(),1L,null,2L,3L,40L,5L,7L,
            "WORK_ORDER_REPORTED",Instant.parse("2026-12-08T00:00:00Z"),null,null,4L);
        doAnswer(inv->{
            Message msg=inv.getArgument(2);
            var body=json.readTree(msg.getBody());
            assertEquals(3,body.get("schemaVersion").asInt());
            assertEquals(7L,body.get("reporterOccupancyVersion").asLong());
            assertEquals(4L,body.get("reporterHomeLocationId").asLong());
            assertEquals(40L,body.get("locationId").asLong());
            CorrelationData c=inv.getArgument(3);
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(eq("fixops.events"),eq("workorder.reported"),any(Message.class),any(CorrelationData.class));
        assertNull(publisher.send(household,UUID.randomUUID()));
    }
    @Test void incompleteHouseholdCannotBeSent() {
        var incomplete=new NotificationEvent(UUID.randomUUID(),1L,null,2L,3L,4L,5L,7L,
            "WORK_ORDER_REPORTED",Instant.parse("2026-12-08T00:00:00Z"));
        assertThrows(IllegalArgumentException.class,()->publisher.send(incomplete,UUID.randomUUID()));
        verifyNoInteractions(rabbit);
    }
}
