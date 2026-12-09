package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class HouseholdProfileReadServiceTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final HouseholdAccountService accounts=mock(HouseholdAccountService.class);
    private final RosterCrypto crypto=mock(RosterCrypto.class);
    private final HouseholdProfileReadService service=new HouseholdProfileReadService(db,accounts,crypto);
    private void fixture(long version,String source,String name,String contact){
        Map<String,Object> row=new HashMap<>();
        row.put("occupancy_version",version);row.put("profile_source",source);
        row.put("name_ciphertext",name);row.put("contact_ciphertext",contact);
        when(db.queryForList(contains("from household_accounts h"),eq(40L),eq(20L),eq(30L))).thenReturn(List.of(row));
    }
    private void auditOk(){when(db.update(contains("HOUSEHOLD_PROFILE_READ"),eq(1L),eq("40"),eq(20L))).thenReturn(1);}
    private void masked(){fixture(2,"ROSTER","cipher-name","cipher-contact");when(crypto.maskedProfile(40,2,"name","cipher-name")).thenReturn("***");when(crypto.maskedProfile(40,2,"contact","cipher-contact")).thenReturn("***-****-1234");}
    @Test void invalidVersionStopsBeforeScope(){assertEquals(400,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"0")).getStatusCode().value());verifyNoInteractions(db,accounts,crypto);}
    @Test void unauthorizedStopsBeforeRead(){doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED")).when(accounts).scope(1,20,30,"HOUSEHOLD_PROFILE_READ");assertEquals(403,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"2")).getStatusCode().value());verifyNoInteractions(db,crypto);}
    @Test void outOfScopeOrClosedOccupancyDenied(){assertEquals(403,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"2")).getStatusCode().value());verifyNoInteractions(crypto);verify(db,never()).update(anyString(),any(Object[].class));}
    @Test void previousVersionRejectedBeforeDecryption(){fixture(3,"ROSTER","cipher-name","cipher-contact");assertEquals(409,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"2")).getStatusCode().value());verifyNoInteractions(crypto);}
    @Test void successReturnsOnlyMaskedDataAfterAudit(){masked();auditOk();var result=service.read(1,20,30,40,"2");assertEquals(new HouseholdProfileReadService.Result("40","2","ROSTER","***","***-****-1234"),result);verify(accounts).scope(1,20,30,"HOUSEHOLD_PROFILE_READ");verify(db).update(contains("HOUSEHOLD_PROFILE_READ"),eq(1L),eq("40"),eq(20L));assertFalse(result.toString().contains("cipher"));}
    @Test void noneProfileHasNullFields(){fixture(2,"NONE",null,null);auditOk();assertEquals(new HouseholdProfileReadService.Result("40","2","NONE",null,null),service.read(1,20,30,40,"2"));}
    @Test void auditFailureBlocksResponse(){masked();assertEquals(500,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"2")).getStatusCode().value());}
    @Test void corruptedCipherFailsClosed(){fixture(2,"ROSTER","bad","cipher-contact");when(crypto.maskedProfile(40,2,"name","bad")).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE"));assertEquals(503,assertThrows(ResponseStatusException.class,()->service.read(1,20,30,40,"2")).getStatusCode().value());verify(db,never()).update(anyString(),any(Object[].class));}
    @Test void queryRestrictsToCurrentOpenOccupancyAndScope(){fixture(2,"NONE",null,null);auditOk();service.read(1,20,30,40,"2");verify(db).queryForList(argThat(sql->sql.contains("ho.occupancy_version=h.occupancy_version")&&sql.contains("ho.ended_at is null")&&sql.contains("p.occupancy_version=h.occupancy_version")&&sql.contains("h.organization_id=?")&&sql.contains("h.complex_id=?")&&sql.contains("om.status='ACTIVE'")),eq(40L),eq(20L),eq(30L));}
}
