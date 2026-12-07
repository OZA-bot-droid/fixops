package com.fixops.member.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class DirectResidentApplicationServiceTest {
    JdbcTemplate db; AssetUnitClient asset; DirectResidentApplicationService service;
    @BeforeEach void setup(){
        db=mock(JdbcTemplate.class); asset=mock(AssetUnitClient.class); service=new DirectResidentApplicationService(db,asset);
        when(db.queryForList(contains("select m.organization_id"),eq(10L))).thenReturn(List.of(Map.of("organization_id",20L)));
        when(db.queryForObject(contains("email_verified=true"),eq(Boolean.class),eq(1L))).thenReturn(true);
        when(asset.directUnits(20L,10L)).thenReturn(List.of(new AssetUnitClient.DirectUnit(100L,"101","201")));
    }
    @Test void unverifiedEmailCannotReadUnits(){
        when(db.queryForObject(contains("email_verified=true"),eq(Boolean.class),eq(1L))).thenReturn(false);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.units(1,10)).getStatusCode().value());
        verifyNoInteractions(asset);
    }
    @Test void unavailableComplexCannotReadUnits(){
        when(db.queryForList(contains("select m.organization_id"),eq(10L))).thenReturn(List.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.units(1,10)).getStatusCode().value());
        verifyNoInteractions(asset);
    }
    @Test void unitsAreScopedToCurrentManagement(){
        assertEquals(100L,service.units(1,10).getFirst().locationId());
        verify(asset).directUnits(20L,10L);
    }
    @Test void staleLocationIdCannotSubmit(){
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.apply(1,10,101,"101","201")).getStatusCode().value());
        verify(db,never()).queryForObject(contains("insert into direct_resident_applications"),eq(Long.class),any(),any(),any(),any(),any(),any());
    }
    @Test void existingPendingApplicationBlocksSubmission(){
        when(db.queryForObject(contains("from direct_resident_applications where"),eq(Boolean.class),eq(1L),eq(10L))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.apply(1,10,100,"101","201")).getStatusCode().value());
        verifyNoInteractions(asset);
    }
    @Test void existingAccessBlocksSubmission(){
        when(db.queryForObject(contains("from member_complex_access"),eq(Boolean.class),eq(1L),eq(20L),eq(10L))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.apply(1,10,100,"101","201")).getStatusCode().value());
        verifyNoInteractions(asset);
    }
    @Test void submissionCreatesPendingRequestAndAuditOnly(){
        when(db.queryForObject(contains("insert into direct_resident_applications"),eq(Long.class),eq(1L),eq(20L),eq(10L),eq(100L),eq("101"),eq("201"))).thenReturn(99L);
        var result=service.apply(1,10,100,"101","201");
        assertEquals(Map.of("id",99L,"status","PENDING_REVIEW"),result);
        verify(db).update(contains("DIRECT_RESIDENT_APPLY"),eq(1L),eq("99"),eq(20L));
        verify(db,never()).update(contains("insert into organization_members"),any(),any());
        verify(db,never()).update(contains("insert into resident_units"),any(),any(),any(),any());
        verify(db,never()).update(contains("insert into member_complex_access"),any(),any());
    }
}
