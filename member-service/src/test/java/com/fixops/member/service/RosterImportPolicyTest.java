package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RosterImportPolicyTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final RosterService service=new RosterService(db,mock(RosterWorkbook.class),mock(RosterCrypto.class));

    private void ready(String mode){
        when(db.queryForList(startsWith("select organization_id from complex_managements"),eq(20L)))
            .thenReturn(List.of(Map.of("organization_id",10L)));
        when(db.queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_WRITE"),eq(20L),eq(10L),eq(1L))).thenReturn(true);
        when(db.queryForList(startsWith("select j.id,j.roster_id,j.base_version"),eq(30L),eq(10L),eq(10L),eq(20L)))
            .thenReturn(List.of(Map.of("id",30L,"roster_id",40L,"base_version",2L,"status","PREVIEW","mode",mode)));
        when(db.queryForObject(startsWith("select version from resident_rosters"),eq(Long.class),eq(40L))).thenReturn(2L);
    }
    @Test void uploadRequiresReadInAdditionToWrite(){
        when(db.queryForList(startsWith("select organization_id from complex_managements"),eq(20L)))
            .thenReturn(List.of(Map.of("organization_id",10L)));
        when(db.queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_WRITE"),eq(20L),eq(10L),eq(1L))).thenReturn(true);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.upload(1L,20L,"FULL",null)).getStatusCode().value());
        verify(db).queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_READ"),eq(20L),eq(10L),eq(1L));
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void readAloneCannotCommit(){
        when(db.queryForList(startsWith("select organization_id from complex_managements"),eq(20L)))
            .thenReturn(List.of(Map.of("organization_id",10L)));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.commit(1L,20L,30L,true)).getStatusCode().value());
        verify(db).queryForObject(eq(AdminPermissionPolicy.CHECK),eq(Boolean.class),eq("ROSTER_WRITE"),eq(20L),eq(10L),eq(1L));
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void fullImportMissingRowsRequireAcknowledgement(){
        ready("FULL");
        when(db.queryForObject(contains("not exists(select 1 from roster_staging_rows"),eq(Boolean.class),eq(40L),eq(30L))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.commit(1L,20L,30L,false)).getStatusCode().value());
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void acknowledgedFullImportChangesRosterNotAccountState(){
        ready("FULL");
        assertEquals(Map.of("id",30L,"status","COMPLETE","version",3L),service.commit(1L,20L,30L,true));
        verify(db).update(startsWith("insert into roster_entries"),eq(40L),eq(30L));
        verify(db).update(startsWith("update resident_rosters set version"),eq(40L));
        verify(db,never()).update(contains("household_accounts"),any(Object[].class));
        verify(db,never()).update(contains("auth_sessions"),any(Object[].class));
        verify(db,never()).update(contains("member_complex_access"),any(Object[].class));
        verify(db,never()).update(startsWith("update roster_entries set status='MOVED_OUT'"),any(Object[].class));
    }
}
