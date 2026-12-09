package com.fixops.member.service;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RosterEntryManagementServiceTest {
    JdbcTemplate db;
    RosterEntryManagementService service;
    @BeforeEach void setup(){db=mock(JdbcTemplate.class);service=new RosterEntryManagementService(db);}
    void scope(){when(db.queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_WRITE"),eq(20L),eq(10L),eq(1L))).thenReturn(true);}
    void entry(String status){when(db.queryForList(contains("for update of e,r"),eq(30L),eq(10L),eq(20L))).thenReturn(List.of(Map.of("id",30L,"roster_id",40L,"building_no","101","unit_no","1001","status",status)));}
    void status(int expected,org.junit.jupiter.api.function.Executable task){assertEquals(expected,assertThrows(ResponseStatusException.class,task).getStatusCode().value());}
    @Test void confirmationRequired(){status(400,()->service.moveOut(1,10,20,30,false));verifyNoInteractions(db);}
    @Test void invalidId(){status(400,()->service.moveOut(1,10,20,0,true));verifyNoInteractions(db);}
    @Test void nonAdmin(){status(403,()->service.moveOut(1,10,20,30,true));}
    @Test void nonAdminCannotList(){status(403,()->service.list(1,10,20,0,20,""));}
    @Test void writeDoesNotImplyRead(){scope();status(403,()->service.list(1,10,20,0,20,""));verify(db).queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_READ"),eq(20L),eq(10L),eq(1L));}
    @Test void readDoesNotImplyWrite(){when(db.queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_READ"),eq(20L),eq(10L),eq(1L))).thenReturn(true);service.list(1,10,20,0,20,"");status(403,()->service.moveOut(1,10,20,30,true));verify(db,never()).update(anyString(),any(Object[].class));}
    @Test void alreadyMovedOut(){scope();entry("MOVED_OUT");status(409,()->service.moveOut(1,10,20,30,true));}
    @Test void rosterOnlyMoveOut(){scope();entry("ACTIVE");when(db.update(contains("update roster_entries set status='MOVED_OUT'"),eq(30L))).thenReturn(1);assertEquals("MOVED_OUT",service.moveOut(1,10,20,30,true).get("status"));verify(db).update(contains("update resident_rosters set version"),eq(40L));verify(db,never()).update(contains("household_accounts"),any(Object[].class));}
}
