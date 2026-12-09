package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class HouseholdProfileIssueTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final AssetUnitClient asset=mock(AssetUnitClient.class);
    final RosterCrypto crypto=mock(RosterCrypto.class);
    final HouseholdOccupancyProfileService profiles=mock(HouseholdOccupancyProfileService.class);
    final HouseholdAccountService accounts=spy(new HouseholdAccountService(db,asset,mock(PasswordEncoder.class)));
    @BeforeEach void setup(){
        ReflectionTestUtils.setField(accounts,"profiles",profiles);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_ISSUE",3L,2L,1L)).thenReturn(true);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",3L,2L,1L)).thenReturn(true);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L)).thenReturn(true);
        when(db.queryForList(contains("for update of m"),eq(4L),eq(2L),eq(3L))).thenReturn(List.of(Map.of("id",4L)));
        when(asset.resolve(2,3,"101","1001")).thenReturn(Optional.of(5L));
        state("VACANT",0);
    }
    void state(String status,long version){
        when(db.queryForList(contains("for update of h"),eq(4L),eq(2L),eq(3L))).thenReturn(List.of(Map.of("occupancy_status",status,"occupancy_version",version,"location_id",5L,"building_no","101","unit_no","1001","login_id","hh-2-3-5")));
    }
    HouseholdAccountService.IssueRequest roster(){return new HouseholdAccountService.IssueRequest("0","VACANT","ROSTER","3","70");}
    @Test void staleOccupancyRejectsBeforeWrites(){
        state("PENDING_ACTIVATION",1);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->accounts.issue(1,2,3,4,roster())).getStatusCode().value());
        verifyNoInteractions(profiles);
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void rosterLinkedBeforeCodeIssue(){
        var result=accounts.issue(1,2,3,4,roster());
        assertEquals("ROSTER",result.get("profileSource"));assertEquals("1",result.get("occupancyVersion"));
        var order=inOrder(db,profiles);
        order.verify(db).update(contains("insert into household_occupancies"),eq(4L),eq(1L));
        order.verify(db).update(contains("update household_accounts set occupancy_status"),eq(1L),eq(4L));
        order.verify(profiles).linkRoster(1,2,3,4,1,5,"101","1001","3","70");
        order.verify(db).update(contains("insert into household_activation_codes"),eq(4L),eq(1L),anyString(),eq(1L));
    }
    @Test void skipDoesNotLink(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",3L,2L,1L)).thenReturn(false);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L)).thenReturn(false);
        var result=accounts.issue(1,2,3,4,new HouseholdAccountService.IssueRequest("0","VACANT","NONE",null,null));
        assertEquals("NONE",result.get("profileSource"));verifyNoInteractions(profiles);
    }
    @Test void reissuePreservesProfile(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",3L,2L,1L)).thenReturn(false);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L)).thenReturn(false);
        state("PENDING_ACTIVATION",1);
        when(db.queryForObject(contains("from household_occupancies"),eq(Boolean.class),eq(4L),eq(1L))).thenReturn(true);
        when(db.queryForObject(contains("select coalesce"),eq(String.class),eq(4L),eq(1L))).thenReturn("ROSTER");
        assertEquals("ROSTER",accounts.issue(1,2,3,4,new HouseholdAccountService.IssueRequest("1","PENDING_ACTIVATION",null,null,null)).get("profileSource"));
        verifyNoInteractions(profiles);
        verify(db,never()).update(contains("insert into household_occupancies"),any(),any());
    }
    @Test void rosterIssueRequiresProfileWrite(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",3L,2L,1L)).thenReturn(false);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->accounts.issue(1,2,3,4,roster())).getStatusCode().value());
        verifyNoInteractions(profiles);
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void rosterIssueRequiresRosterRead(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L)).thenReturn(false);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->accounts.issue(1,2,3,4,roster())).getStatusCode().value());
        verifyNoInteractions(profiles);
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void manualIssueRequiresProfileWrite(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",3L,2L,1L)).thenReturn(false);
        var request=new HouseholdAccountService.IssueRequest("0","VACANT","MANUAL",null,null,"Fixture",null);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->accounts.issue(1,2,3,4,request)).getStatusCode().value());
        verifyNoInteractions(profiles);
        verify(db,never()).update(anyString(),any(Object[].class));
    }
    @Test void manualIssueDoesNotRequireRosterRead(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L)).thenReturn(false);
        var request=new HouseholdAccountService.IssueRequest("0","VACANT","MANUAL",null,null,"Fixture",null);
        assertEquals("MANUAL",accounts.issue(1,2,3,4,request).get("profileSource"));
        verify(profiles).linkManual(1,2,3,4,1,5,"101","1001","Fixture",null);
        verify(db,never()).queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",3L,2L,1L);
    }
    @Test void mismatchedRosterVersionRejects(){
        var service=new HouseholdOccupancyProfileService(db,crypto);
        when(db.queryForList(contains("from roster_entries"),eq(70L),eq(2L),eq(3L),eq(3L),eq("101"),eq("1001"),eq(5L))).thenReturn(List.of());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.linkRoster(1,2,3,4,1,5,"101","1001","3","70")).getStatusCode().value());
        verifyNoInteractions(crypto);
    }
    @Test void encryptionFailurePreventsCodeIssue(){
        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE")).when(profiles).linkRoster(1,2,3,4,1,5,"101","1001","3","70");
        assertEquals(503,assertThrows(ResponseStatusException.class,()->accounts.issue(1,2,3,4,roster())).getStatusCode().value());
        verify(db,never()).update(contains("insert into household_activation_codes"),any(),any(),any(),any());
    }
}
