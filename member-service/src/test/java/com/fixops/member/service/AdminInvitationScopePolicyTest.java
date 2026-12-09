package com.fixops.member.service;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminInvitationScopePolicyTest {
    @Test void buildingRequiresScope(){assertThrows(ResponseStatusException.class,()->AdminInvitationScopePolicy.normalize("BUILDING",List.of()));}
    @Test void factoryRejectsComplex(){assertThrows(ResponseStatusException.class,()->AdminInvitationScopePolicy.normalize("FACTORY",List.of(1L)));assertEquals(List.of(),AdminInvitationScopePolicy.normalize("FACTORY",List.of()));}
    @Test void canonicalSortedUniqueScope(){assertEquals(List.of(1L,2L),AdminInvitationScopePolicy.normalize("BUILDING",List.of(2L,1L)));assertThrows(ResponseStatusException.class,()->AdminInvitationScopePolicy.normalize("BUILDING",List.of(1L,1L)));}
    @Test void unverifiedOrUnmanagedComplexDenied(){var db=mock(JdbcTemplate.class);when(db.queryForList("select id from apartment_complexes where id=? for update",30L)).thenReturn(List.of(Map.of("id",30L)));assertEquals(403,assertThrows(ResponseStatusException.class,()->AdminInvitationScopePolicy.validate(db,20L,1L,List.of(30L))).getStatusCode().value());}
    @Test void authorizedComplexAccepted(){var db=mock(JdbcTemplate.class);when(db.queryForList("select id from apartment_complexes where id=? for update",30L)).thenReturn(List.of(Map.of("id",30L)));when(db.queryForObject(contains("from complex_managements"),eq(Boolean.class),eq(1L),eq(20L),eq(30L))).thenReturn(true);assertDoesNotThrow(()->AdminInvitationScopePolicy.validate(db,20L,1L,List.of(30L)));}
}
