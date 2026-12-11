package com.fixops.inventory.notification;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class InventoryNotificationPayloadTest {
    private InventoryNotificationPayload.Event event(String type,String decision){
        return new InventoryNotificationPayload.Event(UUID.fromString("00000000-0000-0000-0000-000000000001"),1,2,3,4,type,decision,Instant.EPOCH);
    }
    @Test void request(){var e=event("INVENTORY_REQUESTED",null);assertEquals("notification.v4.inventory.requested",e.route());assertTrue(e.body().contains("\"requesterMemberId\":\"3\""));assertFalse(e.body().contains("decision"));}
    @Test void decision(){var e=event("INVENTORY_REQUEST_DECIDED","REJECTED");assertEquals("notification.v4.inventory.request-decided",e.route());assertTrue(e.body().contains("\"decision\":\"REJECTED\""));}
    @Test void invalid(){assertThrows(IllegalArgumentException.class,()->event("INVENTORY_REQUESTED","APPROVED"));assertThrows(IllegalArgumentException.class,()->event("INVENTORY_REQUEST_DECIDED",null));}
}
