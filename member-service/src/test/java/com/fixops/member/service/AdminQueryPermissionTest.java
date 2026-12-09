package com.fixops.member.service;

import com.fixops.member.model.Organization;
import com.fixops.member.repo.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AdminQueryPermissionTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final MemberAdminQueryService queries=new MemberAdminQueryService(db);
    final OrganizationRepository orgs=mock(OrganizationRepository.class);
    final KaptClient kapt=mock(KaptClient.class);
    final ComplexService complexes=new ComplexService(db,orgs,null,null,kapt,null);
    void lock(){when(db.queryForList(contains("for update"),eq(20L))).thenReturn(List.of(Map.of("id",20L)));}
    void organization(){var o=new Organization(1L,"Fixture","BUILDING");o.id=20L;o.status="ACTIVE";when(orgs.findById(20L)).thenReturn(Optional.of(o));when(orgs.findByIdForUpdate(20L)).thenReturn(Optional.of(o));}
    @Test void auditRequiresOwnerEvenWithMemberRead(){
        lock();when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"MEMBER_READ",null,20L,2L)).thenReturn(true);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->queries.audit(20,2,"",0,0,20)).getStatusCode().value());
        verify(db,never()).queryForList(contains("from audit_logs"),any(Object[].class));
    }
    @Test void detailRequiresMemberRead(){
        lock();assertEquals(403,assertThrows(ResponseStatusException.class,()->queries.detail(20,2,3,0,20)).getStatusCode().value());
    }
    @Test void detailFiltersHouseholdsBeforeReturningMember(){
        lock();when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"MEMBER_READ",null,20L,2L)).thenReturn(true);
        when(db.queryForList(contains("join household_complexes ac"),eq(20L),eq(2L),eq(20L),eq(2L),eq(20L),eq(3L))).thenReturn(List.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->queries.detail(20,2,3,0,20)).getStatusCode().value());
        verify(db).queryForList(contains("g.permission_code='HOUSEHOLD_READ'"),eq(20L),eq(2L),eq(20L),eq(2L),eq(20L),eq(3L));
    }
    @Test void delegatedAdminCannotRegisterComplex(){
        organization();assertEquals(403,assertThrows(ResponseStatusException.class,()->complexes.register(2,20,"A123","Fixture","Address")).getStatusCode().value());
        verifyNoInteractions(kapt);
    }
    @Test void delegatedManagementListUsesScopedQuery(){
        organization();when(db.queryForObject(contains("join members u"),eq(Boolean.class),eq(20L),eq(2L))).thenReturn(true);
        var rows=List.<Map<String,Object>>of(Map.of("complex_id",30L));
        when(db.queryForList(contains("null::varchar as review_reason"),eq(2L),eq(20L),eq(20),eq(0L))).thenReturn(rows);
        assertEquals(rows,complexes.managements(2,20,0,20));
    }
    @Test void nonAdminCannotListManagements(){
        organization();assertEquals(403,assertThrows(ResponseStatusException.class,()->complexes.managements(2,20,0,20)).getStatusCode().value());
    }
}
