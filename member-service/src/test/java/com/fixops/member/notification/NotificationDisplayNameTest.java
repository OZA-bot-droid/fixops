package com.fixops.member.notification;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificationDisplayNameTest {
    record Item(Long id,Long location){}
    @Test void exactVerifiedItemOnlyAndNoSharedState(){
        var a=new Item(5L,6L);var b=new Item(5L,9L);
        Set<Item> verified=NotificationVerifiedItems.of(Set.of(a),Map.of("5","  소방펌프  ","99","노출 금지"),Item::id);
        assertEquals(Set.of(a),verified);assertEquals("소방펌프",NotificationVerifiedItems.nameFor(verified,a));
        assertNull(NotificationVerifiedItems.nameFor(verified,b));
        assertNull(NotificationVerifiedItems.nameFor(Set.of(a),a));
        assertNull(NotificationVerifiedItems.clean("a\nb"));assertNull(NotificationVerifiedItems.clean("x".repeat(501)));
    }
    @Test void legacyResponseCannotInjectAnotherIdOrScope(){
        var row=new NotificationLegacyNameClient.Item("WORK_ORDER_REPORTED",5L);
        var request=new NotificationLegacyNameClient.Check(1L,2L,3L,List.of(row));
        var valid=new NotificationLegacyNameClient.NamedItem(row.eventType(),row.resourceId(),"고장 신고");
        assertEquals(Map.of(row,"고장 신고"),NotificationLegacyNameClient.validated(request,new NotificationLegacyNameClient.Result(1L,2L,3L,List.of(valid))));
        assertTrue(NotificationLegacyNameClient.validated(request,new NotificationLegacyNameClient.Result(1L,9L,3L,List.of(valid))).isEmpty());
        assertTrue(NotificationLegacyNameClient.validated(request,new NotificationLegacyNameClient.Result(1L,2L,3L,List.of(new NotificationLegacyNameClient.NamedItem("WORK_ORDER_ASSIGNED",5L,"wrong type")))).isEmpty());
        assertTrue(NotificationLegacyNameClient.validated(request,new NotificationLegacyNameClient.Result(1L,2L,3L,List.of(new NotificationLegacyNameClient.NamedItem("WORK_ORDER_REPORTED",9L,"wrong id")))).isEmpty());
    }
}
