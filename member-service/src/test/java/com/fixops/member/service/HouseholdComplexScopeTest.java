package com.fixops.member.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class HouseholdComplexScopeTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final ComplexService service=new ComplexService(db,null,null,null,null,null);
    @Test void exactCurrentHouseholdReturnsOneUnit(){
        var rows=List.<Map<String,Object>>of(Map.of("location_id",40L,"building_no","101","unit_no","1001"));
        when(db.queryForList(contains("h.occupancy_version=?"),eq(5L),eq(20L),eq(30L),eq(2L))).thenReturn(rows);
        assertEquals(rows,service.findMyResidentUnits(5,20,30,2));
    }
    @Test void missingCurrentScopeFailsClosed(){
        when(db.queryForList(contains("h.occupancy_version=?"),eq(5L),eq(20L),eq(30L),eq(1L))).thenReturn(List.of());
        var e=assertThrows(ResponseStatusException.class,()->service.findMyResidentUnits(5,20,30,1));
        assertEquals(403,e.getStatusCode().value());
    }
    @Test void invalidVersionDoesNotQueryDatabase(){
        assertThrows(ResponseStatusException.class,()->service.findMyResidentUnits(5,20,30,0));
        verifyNoInteractions(db);
    }
}
