package com.fixops.member.web;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class InternalPermissionAuthorizationTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final String asset="a".repeat(48), work="w".repeat(48), inventory="i".repeat(48), ai="q".repeat(48);
    private final InternalAuthorizationController controller=new InternalAuthorizationController(db,asset,work,inventory,ai);
    private final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("5").claim("account_type","PERSONAL").build());
    private InternalAuthorizationController.PermissionScope request(Long complex,String... codes){
        return new InternalAuthorizationController.PermissionScope(20L,complex,List.of(codes));
    }
    @Test void authorizedAdminReturnsExactDecisionAndNoStore(){
        when(db.queryForList(contains("with requested as"),eq("ASSET_READ,LOCATION_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",true)));
        var response=controller.checkPermissions("asset",asset,request(30L,"ASSET_READ","LOCATION_READ"),actor);
        assertEquals(200,response.getStatusCode().value());
        assertEquals("no-store",response.getHeaders().getCacheControl());
        var data=(Map<?,?>)response.getBody().get("data");
        assertEquals(true,data.get("allowed"));assertEquals("ADMIN",data.get("role"));
        assertEquals("OWNER",data.get("adminKind"));assertEquals(30L,data.get("complexId"));
        assertEquals(List.of("ASSET_READ","LOCATION_READ"),data.get("permissionCodes"));
        verify(db).queryForList(contains("with requested as"),eq("ASSET_READ,LOCATION_READ"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractions(db);
    }
    @Test void wrongServiceKeyDeniedBeforeDatabase(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",work,request(30L,"ASSET_READ"),actor)).getStatusCode().value());
        verifyNoInteractions(db);
    }
    @Test void crossServiceAndUnknownCodesDenied(){
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L,"WORKORDER_ASSIGN"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L,"ASSET_FUTURE"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("ai",ai,request(null,"ADMIN_INVITE"),actor));
        verifyNoInteractions(db);
    }
    @Test void duplicateAndEmptyCodesDenied(){
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L,"ASSET_READ","ASSET_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L),actor));
        verifyNoInteractions(db);
    }
    @Test void householdAndOccupancyClaimsDenied(){
        var household=new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("5").claim("account_type","HOUSEHOLD").build());
        var occupancy=new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("5").claim("account_type","PERSONAL").claim("occupancy_version",1L).build());
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L,"ASSET_READ"),household));
        assertThrows(ResponseStatusException.class,()->controller.checkPermissions("asset",asset,request(30L,"ASSET_READ"),occupancy));
        verifyNoInteractions(db);
    }
    @Test void noAuthorizedAdminRowDenied(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.checkPermissions("inventory",inventory,request(null,"STOCK_READ"),actor)).getStatusCode().value());
    }
}
