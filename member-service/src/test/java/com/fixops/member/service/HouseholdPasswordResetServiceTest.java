package com.fixops.member.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class HouseholdPasswordResetServiceTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final HouseholdAccountService accounts=mock(HouseholdAccountService.class);
    final AuthService auth=mock(AuthService.class);
    final PasswordEncoder encoder=mock(PasswordEncoder.class);
    final HouseholdPasswordResetService service=new HouseholdPasswordResetService(db,accounts,auth,encoder);
    final long member=11L, org=2L, complex=3L, actor=1L, version=7L;
    final String id="hh-2-3-11",code="a".repeat(43);
    @Test void administratorWithoutResetPermissionCannotMutate(){
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED")).when(accounts).scope(actor,org,complex,"HOUSEHOLD_READ","HOUSEHOLD_PASSWORD_RESET");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.issue(actor,org,complex,member,"7","분실")).getStatusCode().value());
        verifyNoInteractions(db,auth,encoder);
    }
    @Test void staleOccupancyCannotIssueCode(){
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(member),eq(org),eq(complex))).thenReturn(true);
        when(db.queryForList(contains("h.occupancy_version"),eq(member),eq(org),eq(complex))).thenReturn(List.of(Map.of("occupancy_version",version,"login_id",id,"must_change_password",false)));
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.issue(actor,org,complex,member,"6","분실")).getStatusCode().value());
        verifyNoInteractions(auth,encoder);
    }
    @Test void issuedCodeOnlyChangesCredentials(){
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(member),eq(org),eq(complex))).thenReturn(true);
        when(db.queryForList(contains("h.occupancy_version"),eq(member),eq(org),eq(complex))).thenReturn(List.of(Map.of("occupancy_version",version,"login_id",id,"must_change_password",false)));
        when(encoder.encode(anyString())).thenReturn("hash");
        when(db.update(contains("update members set password_hash"),eq("hash"),eq(member))).thenReturn(1);
        var response=service.issue(actor,org,complex,member,"7","분실");
        assertEquals("7",response.get("occupancyVersion"));
        assertEquals(43,((String)response.get("resetCode")).length());
        verify(auth).revokeMemberSessions(member);
        verify(db,never()).update(contains("update household_accounts"),any(Object[].class));
        verify(db,never()).update(contains("update household_occupancies"),any(Object[].class));
        verify(db,never()).update(contains("update member_complex_access"),any(Object[].class));
    }
    void activeReset(){
        when(db.queryForList(contains("where m.login_id"),eq(id))).thenReturn(List.of(Map.of("member_id",member,"organization_id",org,"complex_id",complex)));
        when(db.queryForList(contains("h.occupancy_version"),eq(member),eq(org),eq(complex))).thenReturn(List.of(Map.of("occupancy_version",version,"login_id",id,"must_change_password",true)));
    }
    @Test void wrongCodeCommitsAttemptWithoutChangingPassword(){
        activeReset();when(db.queryForList(contains("select code_hash,attempts"),eq(member),eq(version))).thenReturn(List.of(Map.of("code_hash",HouseholdAccountService.digest("household-password-reset:"+"b".repeat(43)),"attempts",0)));
        assertFalse(service.confirm(id,code,"new-password-123"));
        verify(db).update(contains("attempts=attempts+1"),eq(member),eq(version));
        verifyNoInteractions(auth,encoder);
    }
    @Test void validCodeChangesOnlyPasswordAndConsumesCode(){
        activeReset();when(db.queryForList(contains("select code_hash,attempts"),eq(member),eq(version))).thenReturn(List.of(Map.of("code_hash",HouseholdAccountService.digest("household-password-reset:"+code),"attempts",0)));
        when(db.update(contains("set consumed_at=now()"),eq(member),eq(version))).thenReturn(1);
        when(encoder.encode("new-password-123")).thenReturn("hash");
        when(db.update(contains("must_change_password=false"),eq("hash"),eq(member))).thenReturn(1);
        assertTrue(service.confirm(id,code,"new-password-123"));
        verify(auth).revokeMemberSessions(member);
        verify(db).update(contains("must_change_password=false"),eq("hash"),eq(member));
    }
    @Test void exhaustedOrMissingCodeCannotReset(){
        activeReset();when(db.queryForList(contains("select code_hash,attempts"),eq(member),eq(version))).thenReturn(List.of(Map.of("code_hash",HouseholdAccountService.digest("household-password-reset:"+code),"attempts",5)));
        assertFalse(service.confirm(id,code,"new-password-123"));verifyNoInteractions(auth,encoder);
    }
    @Test void malformedIdentifierCannotAccessDatabase(){
        assertThrows(ResponseStatusException.class,()->service.confirm("personal-id",code,"new-password-123"));
        verifyNoInteractions(db,auth,encoder);
    }
}
