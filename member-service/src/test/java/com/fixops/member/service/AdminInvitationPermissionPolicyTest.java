package com.fixops.member.service;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static com.fixops.member.service.AdminInvitationPermissionService.*;

class AdminInvitationPermissionPolicyTest {
    private final Map<String,Definition> defs=Map.of("ROSTER_READ",new Definition("COMPLEX",false),"ASSET_READ",new Definition("COMPLEX",true),"STOCK_READ",new Definition("ORG",true));
    private final Map<String,Set<String>> bundles=Map.of("FACILITY",Set.of("ASSET_READ"));
    private Selection select(String scope,String... codes){return new Selection(scope,List.of(codes),List.of());}
    private List<Grant> expand(String kind,Selection... selections){return AdminInvitationPermissionService.expand(kind,List.of(10L,20L),defs,bundles,List.of(selections));}
    @Test void independentComplexPermissions(){assertEquals(List.of(new Grant(10L,"ROSTER_READ"),new Grant(20L,"ASSET_READ")),expand("BUILDING",select("10","ROSTER_READ"),select("20","ASSET_READ")));}
    @Test void organizationAndComplexAreSeparate(){assertEquals(List.of(new Grant(null,"STOCK_READ"),new Grant(10L,"ASSET_READ")),expand("BUILDING",select(null,"STOCK_READ"),select("10","ASSET_READ")));}
    @Test void organizationPermissionCannotBeDisguisedAsComplex(){assertThrows(ResponseStatusException.class,()->expand("BUILDING",select("10","STOCK_READ")));}
    @Test void missingComplexCannotBecomeWildcard(){assertThrows(ResponseStatusException.class,()->expand("BUILDING",select(null,"ASSET_READ")));}
    @Test void outsideInvitationScopeDenied(){assertEquals(403,assertThrows(ResponseStatusException.class,()->expand("BUILDING",select("30","ASSET_READ"))).getStatusCode().value());}
    @Test void factoryCannotUseResidencePermissions(){assertThrows(ResponseStatusException.class,()->expand("FACTORY",select(null,"ROSTER_READ")));assertEquals(List.of(new Grant(null,"ASSET_READ")),expand("FACTORY",select(null,"ASSET_READ")));}
    @Test void factoryCannotUseComplex(){assertThrows(ResponseStatusException.class,()->expand("FACTORY",select("10","ASSET_READ")));}
    @Test void bundleIsExpandedAndDeduplicated(){assertEquals(List.of(new Grant(10L,"ASSET_READ")),expand("BUILDING",new Selection("10",List.of("ASSET_READ"),List.of("FACILITY"))));}
    @Test void unknownAndOwnerOnlyPermissionRejected(){assertThrows(ResponseStatusException.class,()->expand("BUILDING",select(null,"ADMIN_INVITE")));}
    @Test void duplicateScopeRejected(){assertThrows(ResponseStatusException.class,()->expand("BUILDING",select("10","ASSET_READ"),select("10","ROSTER_READ")));}
    @Test void emptyMeansNoPermissions(){assertEquals(List.of(),expand("BUILDING"));}
}
