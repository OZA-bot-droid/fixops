package com.fixops.inventory.request.controller;
import com.fixops.inventory.common.security.InventoryAuthorization;
import com.fixops.inventory.common.security.CurrentMember;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalNotificationInventoryReadControllerTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final InventoryAuthorization authorization=mock(InventoryAuthorization.class);
    final String key="x".repeat(48);
    final InternalNotificationInventoryReadController controller=new InternalNotificationInventoryReadController(db,authorization,key);
    final InternalNotificationInventoryReadController.Item item=new InternalNotificationInventoryReadController.Item(UUID.randomUUID(),5L,"INVENTORY_REQUEST_DECIDED");
    final InternalNotificationInventoryReadController.Check request=new InternalNotificationInventoryReadController.Check(1L,2L,3L,List.of(item));
    @Test void invalidServiceKeyNeverQueriesDatabaseOrAuthorization(){
        assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.check("Bearer token","wrong",request)).getStatusCode().value());
        verifyNoInteractions(db,authorization);
    }
    @Test void rejectsChangedViewerBeforeReadingOutbox(){
        when(authorization.requireOperation("Bearer token",2L,3L,InventoryAuthorization.Operation.PART_REQUEST_READ)).thenReturn(new CurrentMember(9L,"TECHNICIAN",2L,3L));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.check("Bearer token",key,request)).getStatusCode().value());
        verifyNoInteractions(db);
    }
    @Test void duplicateItemsRejectedBeforeAuthorization(){
        var duplicate=new InternalNotificationInventoryReadController.Check(1L,2L,3L,List.of(item,item));
        assertEquals(400,assertThrows(ResponseStatusException.class,()->controller.check("Bearer token",key,duplicate)).getStatusCode().value());
        verifyNoInteractions(db,authorization);
    }
}
