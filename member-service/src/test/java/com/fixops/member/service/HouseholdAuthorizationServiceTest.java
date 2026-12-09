package com.fixops.member.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HouseholdAuthorizationServiceTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final HouseholdAuthorizationService service=new HouseholdAuthorizationService(db);
    private final UUID sid=UUID.randomUUID();
    private void active(){
        when(db.queryForList(anyString(),eq(1L))).thenReturn(List.of(Map.of("membership_id",2L,"organization_id",3L,"complex_id",4L,"location_id",5L,"occupancy_version",2L)));
    }
    @Test void displayNameUsesAuthorizedComplexAndOrganization(){
        var scope = new HouseholdAuthorizationService.Scope(1L,2L,3L,4L,5L,2L);
        when(db.queryForList(contains("c.display_name"),eq(String.class),eq(4L),eq(3L)))
            .thenReturn(List.of(" 실제 단지명 "));
        assertEquals(Optional.of("실제 단지명"),service.displayName(scope));
        when(db.queryForList(contains("c.display_name"),eq(String.class),eq(4L),eq(3L)))
            .thenReturn(List.of(" "));
        assertTrue(service.displayName(scope).isEmpty());
    }
    @Test void previousOccupantDenied(){
        active();
        assertThrows(ResponseStatusException.class,()->service.requireSession(1L,sid,1L));
        verify(db,never()).queryForObject(anyString(),eq(Boolean.class),any(),any(),any());
    }
    @Test void missingCurrentOccupancyDenied(){
        when(db.queryForList(anyString(),eq(1L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->service.requireSession(1L,sid,2L));
    }
    @Test void revokedSessionDenied(){
        active();
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(sid),eq(1L),eq(2L))).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->service.requireSession(1L,sid,2L));
    }
    @Test void currentOccupantLimitedToOwnUnit(){
        active();
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(sid),eq(1L),eq(2L))).thenReturn(true);
        assertEquals(5L,service.requireResource(1L,sid,2L,3L,4L,5L).locationId());
        assertThrows(ResponseStatusException.class,()->service.requireResource(1L,sid,2L,3L,4L,6L));
        assertThrows(ResponseStatusException.class,()->service.requireResource(1L,sid,2L,3L,4L,null));
    }
}
