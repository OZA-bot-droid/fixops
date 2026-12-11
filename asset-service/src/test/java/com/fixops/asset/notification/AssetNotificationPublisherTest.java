package com.fixops.asset.notification;
import java.time.Instant;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageDeliveryMode;
import static org.junit.jupiter.api.Assertions.*;
class AssetNotificationPublisherTest {
    @Test void payloadUsesStableIdentityAndExactStringIds(){
        UUID id=UUID.randomUUID();
        var e=new AssetNotificationPublisher.Event(id,Long.MAX_VALUE,2,3L,4,Instant.EPOCH);
        var msg=AssetNotificationPublisher.message(e);
        String body=new String(msg.getBody(),StandardCharsets.UTF_8);
        assertEquals(id.toString(),msg.getMessageProperties().getMessageId());
        assertEquals(MessageDeliveryMode.PERSISTENT,msg.getMessageProperties().getDeliveryMode());
        assertTrue(body.contains("\"resourceId\":\"9223372036854775807\""));
        assertTrue(body.contains("\"complexId\":\"3\""));
        assertTrue(body.contains("\"subject\":{}"));
        assertArrayEquals(msg.getBody(),AssetNotificationPublisher.message(e).getBody());
        assertTrue(new String(AssetNotificationPublisher.message(new AssetNotificationPublisher.Event(id,1,2,null,4,Instant.EPOCH)).getBody(),StandardCharsets.UTF_8).contains("\"complexId\":null"));
    }
}
