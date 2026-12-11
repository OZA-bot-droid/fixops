package com.fixops.member.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class NotificationInventoryProofContractTest {
    @Test void exactImmutableIdentity(){
        UUID id=UUID.randomUUID();var e=new NotificationEventV4Decoder.Event(id,NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED,Instant.EPOCH,2,null,null,1,null,4L,new NotificationEventV4Decoder.Decision(3,"APPROVED"));
        var r=NotificationSourceVerificationClient.proofRequest(e);
        assertEquals(id.toString(),r.get("eventId"));assertEquals(4L,r.get("actorMemberId"));assertEquals(Instant.EPOCH.toString(),r.get("occurredAt"));assertEquals("APPROVED",r.get("status"));assertEquals(9,r.size());
    }
    @Test void missingActorRejected(){var e=new NotificationEventV4Decoder.Event(UUID.randomUUID(),NotificationEventV4Decoder.Type.INVENTORY_REQUESTED,Instant.EPOCH,2,null,null,1,null,null,new NotificationEventV4Decoder.Requester(3));assertNull(NotificationSourceVerificationClient.proofRequest(e));}
}
