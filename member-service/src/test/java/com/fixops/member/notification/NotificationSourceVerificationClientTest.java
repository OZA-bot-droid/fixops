package com.fixops.member.notification;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class NotificationSourceVerificationClientTest {
    final ObjectMapper json=new ObjectMapper();
    NotificationEventV4Decoder.Event event(NotificationEventV4Decoder.Type type,Long complex,Long location,UUID operation,NotificationEventV4Decoder.Subject subject){
        return new NotificationEventV4Decoder.Event(UUID.randomUUID(),type,Instant.EPOCH,2,complex,location,Long.MAX_VALUE,operation,5L,subject);
    }
    @Test void inventoryDoesNotCertifyUnstoredComplexOrLocation(){
        var type=NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED;
        var subject=new NotificationEventV4Decoder.Decision(5,"REJECTED");
        var r=NotificationSourceVerificationClient.request(event(type,null,null,null,subject));
        assertEquals("REJECTED",r.get("status"));assertEquals(5L,r.get("requesterMemberId"));
        assertNull(NotificationSourceVerificationClient.request(event(type,3L,null,null,subject)));
        assertNull(NotificationSourceVerificationClient.request(event(type,null,4L,null,subject)));
    }
    @Test void bookingHouseholdProofIsNotYetAvailable(){
        var type=NotificationEventV4Decoder.Type.BOOKING_CONFIRMED;
        assertNull(NotificationSourceVerificationClient.request(event(type,3L,4L,null,new NotificationEventV4Decoder.Booking(8,5,2L,9L))));
        var r=NotificationSourceVerificationClient.request(event(type,3L,4L,null,new NotificationEventV4Decoder.Booking(8,5,null,null)));
        assertEquals(8L,r.get("workOrderId"));assertTrue(r.containsKey("requesterOccupancyVersion"));assertNull(r.get("requesterOccupancyVersion"));
    }
    @Test void aiRequiresOperationProof(){
        var type=NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED;
        var subject=new NotificationEventV4Decoder.Requester(5);
        assertNull(NotificationSourceVerificationClient.request(event(type,3L,null,null,subject)));
        var op=UUID.randomUUID();
        assertEquals(op.toString(),NotificationSourceVerificationClient.request(event(type,3L,null,op,subject)).get("operationId"));
    }
    @Test void exactResponseRejectsChangedMissingExtraAndStringIds(){
        var r=NotificationSourceVerificationClient.request(event(NotificationEventV4Decoder.Type.ASSET_REGISTERED,null,4L,null,new NotificationEventV4Decoder.Empty()));
        String body=json.writeValueAsString(r);
        assertTrue(NotificationSourceVerificationClient.matches(r,json.readTree(body)));
        assertFalse(NotificationSourceVerificationClient.matches(r,json.readTree(body.replace("9223372036854775807","9223372036854775808"))));
        assertFalse(NotificationSourceVerificationClient.matches(r,json.readTree(body.replace("9223372036854775807","\"9223372036854775807\""))));
        assertFalse(NotificationSourceVerificationClient.matches(r,json.readTree(body.replace(",\"complexId\":null",""))));
        assertFalse(NotificationSourceVerificationClient.matches(r,json.readTree(body.substring(0,body.length()-1)+",\"extra\":true}")));
    }
}
