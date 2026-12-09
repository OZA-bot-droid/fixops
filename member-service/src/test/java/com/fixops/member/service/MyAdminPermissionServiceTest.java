package com.fixops.member.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class MyAdminPermissionServiceTest {
    private Map<String,Object> row(long membership,boolean owner,Long complex,String code){
        Map<String,Object> r=new HashMap<>();
        r.put("membership_id",membership);r.put("organization_id",20L);r.put("kind","BUILDING");
        r.put("is_owner",owner);r.put("complex_id",complex);r.put("code",code);return r;
    }
    @Test void returnsOnlyExactEffectiveGrants(){
        var s=MyAdminPermissionService.snapshot(List.of(row(9,false,null,"STOCK_WRITE"),row(9,false,30L,"WORKORDER_READ")),20);
        assertEquals("DELEGATED",s.adminKind());
        assertEquals("9",s.membershipId());
        assertEquals(List.of(new MyAdminPermissionService.Grant(null,"STOCK_WRITE"),new MyAdminPermissionService.Grant("30","WORKORDER_READ")),s.permissions());
    }
    @Test void emptyGrantSetDoesNotImplyAccess(){
        var s=MyAdminPermissionService.snapshot(List.of(row(9,false,null,null)),20);
        assertTrue(s.permissions().isEmpty());
    }
    @Test void rejectsMissingOrAmbiguousMembership(){
        assertThrows(ResponseStatusException.class,()->MyAdminPermissionService.snapshot(List.of(),20));
        assertThrows(ResponseStatusException.class,()->MyAdminPermissionService.snapshot(List.of(row(9,false,null,"STOCK_WRITE"),row(10,false,null,"STOCK_READ")),20));
    }
}
