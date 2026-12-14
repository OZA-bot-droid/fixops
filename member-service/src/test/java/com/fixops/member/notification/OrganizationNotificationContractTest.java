package com.fixops.member.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class OrganizationNotificationContractTest {
    @Test void exactWireAndRoutes() throws Exception {
        var json=new ObjectMapper();
        for(var t:NotificationEventV4Decoder.Type.values()){
            if(!OrganizationNotificationInbox.lifecycle(t))continue;
            var id=UUID.randomUUID();var e=new OrganizationNotificationRelay.Event(id,Long.MAX_VALUE,7,t,Instant.EPOCH);
            var p=new MessageProperties();p.setMessageId(id.toString());p.setReceivedExchange(NotificationMessagingTopology.EVENTS);p.setReceivedRoutingKey(t.route);
            var m=new Message(json.writeValueAsBytes(OrganizationNotificationRelay.envelope(e)),p);
            var decoded=NotificationEventV4Decoder.decode(json.readTree(m.getBody()),m);
            assertEquals(t,decoded.type());assertEquals(Long.MAX_VALUE,decoded.organizationId());assertEquals(decoded.organizationId(),decoded.resourceId());assertInstanceOf(NotificationEventV4Decoder.Empty.class,decoded.subject());
            p.setReceivedRoutingKey("workorder.reported");assertThrows(IllegalArgumentException.class,()->NotificationEventV4Decoder.decode(json.readTree(m.getBody()),m));
        }
    }
    @Test void legacyNotLifecycle(){assertFalse(OrganizationNotificationInbox.lifecycle(NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED));}
}
