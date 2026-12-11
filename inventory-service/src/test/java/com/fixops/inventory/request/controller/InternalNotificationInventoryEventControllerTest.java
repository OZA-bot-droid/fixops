package com.fixops.inventory.request.controller;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class InternalNotificationInventoryEventControllerTest {
    private static final String KEY="x".repeat(48);
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final InternalNotificationInventoryEventController controller=new InternalNotificationInventoryEventController(db,KEY);
    private InternalNotificationInventoryEventController.Check request(){return new InternalNotificationInventoryEventController.Check(1L,2L,null,null,3L,"APPROVED",UUID.randomUUID().toString(),4L,Instant.EPOCH.toString());}
    @Test void rejectsWrongKeyBeforeDatabase(){assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.check("Bearer wrong",request())).getStatusCode().value());verifyNoInteractions(db);}
    @Test void matchesExactImmutableTransition(){var r=request();when(db.queryForObject(anyString(),eq(Boolean.class),eq(UUID.fromString(r.eventId())),eq(1L),eq(2L),eq(3L),eq(4L),eq("INVENTORY_REQUEST_DECIDED"),eq("APPROVED"),eq(java.sql.Timestamp.from(Instant.EPOCH)))).thenReturn(true);assertEquals(r,controller.check("Bearer "+KEY,r));}
    @Test void missingProofRejected(){assertEquals(404,assertThrows(ResponseStatusException.class,()->controller.check("Bearer "+KEY,request())).getStatusCode().value());}
}
