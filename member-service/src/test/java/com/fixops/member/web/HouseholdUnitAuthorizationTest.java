package com.fixops.member.web;

import com.fixops.member.service.ComplexService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HouseholdUnitAuthorizationTest {
    private final ComplexService service=mock(ComplexService.class);
    private final ComplexController controller=new ComplexController(service,null,null,null);
    private JwtAuthenticationToken token(String type,Object version){
        var builder=Jwt.withTokenValue("test").header("alg","RS256").subject("5").claim("account_type",type);
        if(version!=null)builder.claim("occupancy_version",version);
        return new JwtAuthenticationToken(builder.build());
    }
    @Test void personalTokenCannotReadHouseholdScope(){
        var e=assertThrows(ResponseStatusException.class,()->controller.findMyResidentUnits(20,30,token("PERSONAL",1L)));
        assertEquals(403,e.getStatusCode().value());
        verifyNoInteractions(service);
    }
    @Test void missingOrInvalidVersionCannotReadHouseholdScope(){
        for(Object v : new Object[]{null,0L,-1L,"1"}) {
            assertThrows(ResponseStatusException.class,()->controller.findMyResidentUnits(20,30,token("HOUSEHOLD",v)));
        }
        verifyNoInteractions(service);
    }
    @Test void forwardsExactScopeAndVersionWithNoStore(){
        var rows=List.<Map<String,Object>>of(Map.of("location_id",40L,"building_no","101","unit_no","1001"));
        when(service.findMyResidentUnits(5,20,30,2L)).thenReturn(rows);
        var result=controller.findMyResidentUnits(20,30,token("HOUSEHOLD",2L));
        assertEquals(200,result.getStatusCode().value());
        assertEquals(rows,result.getBody().get("data"));
        assertTrue(result.getHeaders().getCacheControl().contains("no-store"));
        verify(service).findMyResidentUnits(5,20,30,2L);
    }
}
