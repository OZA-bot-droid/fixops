package com.fixops.member.notification;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class NotificationV4InventoryBatchClientTest {
    @Test void exactIdentityAndSubset(){
        var item=new NotificationV4InventoryBatchClient.Item(UUID.randomUUID(),5L,"INVENTORY_REQUEST_DECIDED");
        var req=new NotificationV4InventoryBatchClient.Check(1L,2L,3L,List.of(item));
        assertEquals(Set.of(item),NotificationV4InventoryBatchClient.validated(req,new NotificationV4InventoryBatchClient.Result(1L,2L,3L,List.of(item))));
        assertThrows(ResponseStatusException.class,()->NotificationV4InventoryBatchClient.validated(req,new NotificationV4InventoryBatchClient.Result(9L,2L,3L,List.of(item))));
        assertThrows(ResponseStatusException.class,()->NotificationV4InventoryBatchClient.validated(req,new NotificationV4InventoryBatchClient.Result(1L,2L,3L,List.of(new NotificationV4InventoryBatchClient.Item(item.eventId(),6L,item.eventType())))));
    }
}
