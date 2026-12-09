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

class HouseholdRosterCandidateServiceTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final HouseholdAccountService accounts=mock(HouseholdAccountService.class);
    private final AssetUnitClient asset=mock(AssetUnitClient.class);
    private final RosterCrypto crypto=mock(RosterCrypto.class);
    private final HouseholdRosterCandidateService service=new HouseholdRosterCandidateService(db,accounts,asset,crypto);
    private void household(){
        when(db.queryForList(contains("from household_accounts h"),eq(40L),eq(20L),eq(30L))).thenReturn(List.of(Map.of("location_id",50L,"building_no","101","unit_no","1001","occupancy_status","VACANT","occupancy_version",0L)));
        when(asset.resolve(20,30,"101","1001")).thenReturn(Optional.of(50L));
    }
    private void roster(){when(db.queryForList(contains("select id,version from resident_rosters"),eq(20L),eq(30L))).thenReturn(List.of(Map.of("id",60L,"version",3L)));}
    private Map<String,Object> row(long id){return Map.of("id",id,"name","Fixture "+id,"contact_ciphertext","cipher","contact_lookup_hmac","lookup");}
    private void rows(List<Map<String,Object>> rows){when(db.queryForList(contains("from roster_entries e"),eq(60L),eq(20L),eq(30L),eq("101"),eq("1001"),eq(50L),eq(101))).thenReturn(rows);when(crypto.maskedContact(60,"cipher","lookup")).thenReturn("***-****-1234");}
    @Test void invalidIdsFailBeforeScope(){assertThrows(ResponseStatusException.class,()->service.find(1,20,30,0));verifyNoInteractions(db,accounts,asset,crypto);}
    @Test void unauthorizedCannotRead(){doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED")).when(accounts).scope(1,20,30,"ROSTER_READ");assertThrows(ResponseStatusException.class,()->service.find(1,20,30,40));verifyNoInteractions(db,asset,crypto);}
    @Test void foreignHouseholdCannotRead(){assertEquals(403,assertThrows(ResponseStatusException.class,()->service.find(1,20,30,40)).getStatusCode().value());verifyNoInteractions(asset,crypto);}
    @Test void mismatchedAssetFailsClosed(){household();when(asset.resolve(20,30,"101","1001")).thenReturn(Optional.of(51L));assertEquals(409,assertThrows(ResponseStatusException.class,()->service.find(1,20,30,40)).getStatusCode().value());verifyNoInteractions(crypto);}
    @Test void noRosterReturnsNoneWithoutCrypto(){household();var result=service.find(1,20,30,40);assertEquals("NONE",result.matchType());assertNull(result.rosterVersion());assertEquals(0,result.candidateCount());verifyNoInteractions(crypto);}
    @Test void existingRosterWithoutMatchesReturnsVersion(){household();roster();rows(List.of());var result=service.find(1,20,30,40);assertEquals("NONE",result.matchType());assertEquals("3",result.rosterVersion());}
    @Test void oneCandidateReturnsMaskedContactAndAudits(){household();roster();rows(List.of(row(70)));var result=service.find(1,20,30,40);assertEquals("SINGLE",result.matchType());assertEquals(List.of(new HouseholdRosterCandidateService.Candidate("70","Fixture 70","***-****-1234")),result.candidates());assertEquals("0",result.occupancyVersion());verify(db).update(contains("HOUSEHOLD_ROSTER_CANDIDATES_READ"),eq(1L),eq("40"),eq(20L));}
    @Test void multipleCandidatesRemainDistinct(){household();roster();rows(List.of(row(70),row(71)));var result=service.find(1,20,30,40);assertEquals("MULTIPLE",result.matchType());assertEquals(2,result.candidateCount());}
    @Test void overflowIsNotSilentlyTruncated(){household();roster();rows(Collections.nCopies(101,row(70)));assertEquals(409,assertThrows(ResponseStatusException.class,()->service.find(1,20,30,40)).getStatusCode().value());verifyNoInteractions(crypto);}
    @Test void exactScopeAndActiveConditionsArePresent(){household();roster();rows(List.of());service.find(1,20,30,40);verify(db).queryForList(argThat(sql->sql.contains("r.organization_id=?")&&sql.contains("r.complex_id=?")&&sql.contains("r.status='ACTIVE'")&&sql.contains("e.status='ACTIVE'")&&sql.contains("e.building_no=?")&&sql.contains("e.unit_no=?")&&sql.contains("e.location_id is null or e.location_id=?")&&sql.contains("e.move_out is null")),eq(60L),eq(20L),eq(30L),eq("101"),eq("1001"),eq(50L),eq(101));}
}
