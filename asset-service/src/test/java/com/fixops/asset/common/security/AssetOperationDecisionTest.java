package com.fixops.asset.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class AssetOperationDecisionTest {
    AssetAuthorization.OperationDecision decision(String role,String admin,String operation,Long complex){
        return new AssetAuthorization.OperationDecision(1L,2L,3L,complex,"BUILDING",role,true,"PERSONAL",admin,operation);
    }
    @Test void exactDelegatedScopeAccepted(){
        assertEquals("ADMIN",AssetAuthorization.validateOperation(decision("ADMIN","DELEGATED","ASSET_READ",4L),3L,4L,"ASSET_READ",true).role());
    }
    @Test void mismatchedScopeOrOperationDenied(){
        var d=decision("ADMIN","OWNER","ASSET_READ",4L);
        assertThrows(ResponseStatusException.class,()->AssetAuthorization.validateOperation(d,3L,5L,"ASSET_READ",true));
        assertThrows(ResponseStatusException.class,()->AssetAuthorization.validateOperation(d,3L,4L,"LOCATION_READ",true));
    }
    @Test void technicianReadButNotWrite(){
        assertEquals("TECHNICIAN",AssetAuthorization.validateOperation(decision("TECHNICIAN",null,"LOCATION_READ",4L),3L,4L,"LOCATION_READ",true).role());
        assertThrows(ResponseStatusException.class,()->AssetAuthorization.validateOperation(decision("TECHNICIAN",null,"LOCATION_WRITE",4L),3L,4L,"LOCATION_WRITE",false));
    }
    @Test void organizationCategoryWriteOnlyOwner(){
        assertDoesNotThrow(()->AssetAuthorization.validateOperation(decision("ADMIN","OWNER","CATEGORY_WRITE",null),3L,null,"CATEGORY_WRITE",false));
        assertThrows(ResponseStatusException.class,()->AssetAuthorization.validateOperation(decision("ADMIN","DELEGATED","CATEGORY_WRITE",null),3L,null,"CATEGORY_WRITE",false));
    }
}
