package com.fixops.member.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class OrganizationAdminPolicyTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    @Test void ownerLookupUsesOrganizationAndMember() {
        when(db.queryForObject(contains("organization_admin_owners"),eq(Boolean.class),eq(20L),eq(5L))).thenReturn(true);
        assertTrue(OrganizationAdminPolicy.isOwner(db,20,5));
        assertFalse(OrganizationAdminPolicy.isOwner(db,21,5));
    }
    @Test void liveOwnerAuthorizationAllowsEligibleOwner() {
        when(db.queryForObject(contains("m.email_verified and not m.platform_admin"),eq(Boolean.class),eq(20L),eq(5L))).thenReturn(true);
        assertDoesNotThrow(()->OrganizationAdminPolicy.requireOwner(db,20,5));
    }
    @Test void ordinaryAdminCannotActAsOwner() {
        assertEquals(403,assertThrows(ResponseStatusException.class,()->OrganizationAdminPolicy.requireOwner(db,20,6)).getStatusCode().value());
    }
    @Test void invalidIdsFailWithoutQuery() {
        assertThrows(ResponseStatusException.class,()->OrganizationAdminPolicy.requireOwner(db,0,5));
        verifyNoInteractions(db);
    }
}
