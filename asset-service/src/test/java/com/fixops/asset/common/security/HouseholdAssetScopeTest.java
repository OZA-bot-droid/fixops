package com.fixops.asset.common.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdAssetScopeTest {
    @Test void personalLegacyResponseRemainsCompatible(){
        assertTrue(new AssetAuthorization.Decision(1L,2L,3L,"BUILDING","ADMIN",true).validScope());
    }
    @Test void onlyPositiveBuildingUserOccupancyIsValid(){
        assertTrue(new AssetAuthorization.Decision(1L,2L,3L,"BUILDING","USER",true,"HOUSEHOLD",2L).validScope());
        assertFalse(new AssetAuthorization.Decision(1L,2L,3L,"BUILDING","ADMIN",true,"HOUSEHOLD",2L).validScope());
        assertFalse(new AssetAuthorization.Decision(1L,2L,3L,"FACTORY","USER",true,"HOUSEHOLD",2L).validScope());
        assertFalse(new AssetAuthorization.Decision(1L,2L,3L,"BUILDING","USER",true,"HOUSEHOLD",null).validScope());
        assertFalse(new AssetAuthorization.Decision(1L,2L,3L,"BUILDING","USER",true,"PERSONAL",2L).validScope());
    }
}
