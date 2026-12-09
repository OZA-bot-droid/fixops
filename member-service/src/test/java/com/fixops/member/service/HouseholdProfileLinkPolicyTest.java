package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import static org.mockito.Mockito.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class HouseholdProfileLinkPolicyTest {
    private HouseholdProfileLinkService.Request req(String state,String source,boolean confirmed){return new HouseholdProfileLinkService.Request("2",state,source,"3","70",confirmed);}
    @Test void permitsNoneAndConfirmedManual(){assertDoesNotThrow(()->HouseholdProfileLinkService.validate(req("ACTIVE","NONE",false)));assertDoesNotThrow(()->HouseholdProfileLinkService.validate(req("PENDING_ACTIVATION","MANUAL",true)));}
    @Test void rejectsUnconfirmedManual(){assertThrows(ResponseStatusException.class,()->HouseholdProfileLinkService.validate(req("ACTIVE","MANUAL",false)));}
    @Test void rejectsRosterAndVacant(){assertThrows(ResponseStatusException.class,()->HouseholdProfileLinkService.validate(req("ACTIVE","ROSTER",true)));assertThrows(ResponseStatusException.class,()->HouseholdProfileLinkService.validate(req("VACANT","NONE",false)));}
    @Test void linkRequiresBothPermissionsBeforeReadingProfile(){
        var db=mock(JdbcTemplate.class);
        var accounts=mock(HouseholdAccountService.class);
        var asset=mock(AssetUnitClient.class);
        var profiles=mock(HouseholdOccupancyProfileService.class);
        var service=new HouseholdProfileLinkService(db,accounts,asset,profiles);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED"))
            .when(accounts).scope(1,20,30,"ROSTER_READ","HOUSEHOLD_PROFILE_WRITE");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.link(1,20,30,40,req("ACTIVE","NONE",false))).getStatusCode().value());
        verify(accounts).scope(1,20,30,"ROSTER_READ","HOUSEHOLD_PROFILE_WRITE");
        verifyNoInteractions(db,asset,profiles);
    }
    @Test void rejectsZeroVersion(){assertThrows(ResponseStatusException.class,()->HouseholdProfileLinkService.validate(new HouseholdProfileLinkService.Request("0","ACTIVE","NONE","3","70",false)));}
}
