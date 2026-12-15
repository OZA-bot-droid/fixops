package com.fixops.member.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlatformReviewHistoryServiceTest {
    @Test void refusesNonPlatformBeforeQuery() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForObject(PlatformReviewHistoryService.PLATFORM_CHECK,Boolean.class,5L)).thenReturn(false);
        var service=new PlatformReviewHistoryService(db);
        assertEquals(403,assertThrows(ResponseStatusException.class,
            ()->service.read(5L,"COMPLEX","ALL","",30,0,20)).getStatusCode().value());
        verify(db).queryForObject(PlatformReviewHistoryService.PLATFORM_CHECK,Boolean.class,5L);
        verifyNoMoreInteractions(db);
    }
    @Test void invalidFilterDoesNotReadDatabase() {
        var db=mock(JdbcTemplate.class);
        var service=new PlatformReviewHistoryService(db);
        assertEquals(400,assertThrows(ResponseStatusException.class,
            ()->service.read(5L,"COMPLEX","PENDING_APPROVAL","",30,0,20)).getStatusCode().value());
        verifyNoInteractions(db);
    }
    @Test void paginatesAndNormalizesQueryWithoutChangingSql() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForObject(PlatformReviewHistoryService.PLATFORM_CHECK,Boolean.class,5L)).thenReturn(true);
        List<Map<String,Object>> rows=List.of(Map.of("id","2"),Map.of("id","1"));
        when(db.queryForList(PlatformReviewHistoryService.SQL,"ORGANIZATION","ALL","ALL",30,30,"alpha","alpha",2,1L)).thenReturn(rows);
        var page=new PlatformReviewHistoryService(db).read(5L,"ORGANIZATION","ALL"," Alpha ",30,1,1);
        assertEquals(List.of(Map.of("id","2")),page.get("items"));
        assertEquals(true,page.get("hasNext"));
        verify(db,times(2)).queryForObject(PlatformReviewHistoryService.PLATFORM_CHECK,Boolean.class,5L);
    }
    @Test void rejectsRevocationBeforeResponse() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForObject(PlatformReviewHistoryService.PLATFORM_CHECK,Boolean.class,5L)).thenReturn(true,false);
        when(db.queryForList(PlatformReviewHistoryService.SQL,"COMPLEX","ALL","ALL",0,0,"","",21,0L)).thenReturn(List.of());
        assertEquals(403,assertThrows(ResponseStatusException.class,
            ()->new PlatformReviewHistoryService(db).read(5L,"COMPLEX","ALL","",0,0,20)).getStatusCode().value());
    }
}
