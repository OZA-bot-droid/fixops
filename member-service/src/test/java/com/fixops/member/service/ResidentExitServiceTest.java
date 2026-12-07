package com.fixops.member.service;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class ResidentExitServiceTest {
    JdbcTemplate db; AuthService auth; ResidentExitService service;
    @BeforeEach void setup(){db=mock(JdbcTemplate.class);auth=mock(AuthService.class);service=new ResidentExitService(db,auth);}
    void scope(){when(db.queryForObject(contains("complex_managements"),eq(Boolean.class),eq(10L),eq(20L),eq(1L))).thenReturn(true);}
    void entry(String status){when(db.queryForList(contains("for update of e,r"),eq(30L),eq(10L),eq(20L))).thenReturn(List.of(Map.of("id",30L,"roster_id",40L,"building_no","101","unit_no","1001","contact_lookup_hmac","fixture","status",status)));}
    void link(long org){when(db.queryForList(contains("for update of u,m"),eq(30L))).thenReturn(List.of(Map.of("id",50L,"organization_member_id",60L,"complex_id",20L,"member_id",2L,"organization_id",org,"role","USER")));}
    void status(int expected,org.junit.jupiter.api.function.Executable task){assertEquals(expected,assertThrows(ResponseStatusException.class,task).getStatusCode().value());verifyNoInteractions(auth);}
    @Test void confirmationRequired(){status(400,()->service.exit(1,10,20,30,null,"MOVE_OUT",false));verifyNoInteractions(db);}
    @Test void invalidAction(){status(400,()->service.exit(1,10,20,30,null,"OTHER",true));}
    @Test void nonAdmin(){status(403,()->service.exit(1,10,20,30,null,"MOVE_OUT",true));}
    @Test void alreadyMovedOut(){scope();entry("MOVED_OUT");status(409,()->service.exit(1,10,20,30,null,"MOVE_OUT",true));}
    @Test void unlinkedDisconnect(){scope();entry("ACTIVE");status(409,()->service.exit(1,10,20,30,null,"DISCONNECT",true));}
    @Test void staleConnection(){scope();entry("ACTIVE");link(10);status(409,()->service.exit(1,10,20,30,51L,"MOVE_OUT",true));}
    @Test void crossOrgLink(){scope();entry("ACTIVE");link(99);status(409,()->service.exit(1,10,20,30,50L,"DISCONNECT",true));}
    @Test void unlinkedMoveOut(){scope();entry("ACTIVE");when(db.update(contains("update roster_entries set status='MOVED_OUT'"),eq(30L))).thenReturn(1);assertEquals("MOVED_OUT",service.exit(1,10,20,30,null,"MOVE_OUT",true).get("status"));verifyNoInteractions(auth);verify(db).update(contains("update resident_rosters set version"),eq(40L));}
    @Test void linkedDisconnect(){scope();entry("ACTIVE");link(10);when(db.update(contains("update resident_units set status='REVOKED'"),eq(50L))).thenReturn(1);assertEquals("ACTIVE",service.exit(1,10,20,30,50L,"DISCONNECT",true).get("status"));verify(db).update(contains("not exists(select 1 from resident_units"),eq(60L),eq(20L));verify(auth).revokeMemberSessions(2L);verify(db,never()).update(contains("update roster_entries set status='MOVED_OUT'"),eq(30L));}
}
