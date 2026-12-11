package com.fixops.member.notification;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class NotificationV4BookingBatchClientTest {
    @Test void exactIdentityAndSubset(){
        var item=new NotificationV4BookingBatchClient.Item(UUID.randomUUID(),5L,"BOOKING_CONFIRMED");
        var req=new NotificationV4BookingBatchClient.Check(1L,2L,3L,List.of(item));
        assertEquals(Set.of(item),NotificationV4BookingBatchClient.validated(req,new NotificationV4BookingBatchClient.Result(1L,2L,3L,List.of(item))));
        assertThrows(ResponseStatusException.class,()->NotificationV4BookingBatchClient.validated(req,new NotificationV4BookingBatchClient.Result(9L,2L,3L,List.of(item))));
        assertThrows(ResponseStatusException.class,()->NotificationV4BookingBatchClient.validated(req,new NotificationV4BookingBatchClient.Result(1L,2L,3L,List.of(new NotificationV4BookingBatchClient.Item(item.eventId(),6L,item.eventType())))));
    }
}
