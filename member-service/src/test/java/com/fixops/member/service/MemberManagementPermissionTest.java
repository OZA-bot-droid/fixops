package com.fixops.member.service;

import com.fixops.member.model.Organization;
import com.fixops.member.model.Member;
import com.fixops.member.repo.OrganizationRepository;
import com.fixops.member.repo.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemberManagementPermissionTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final OrganizationRepository orgs=mock(OrganizationRepository.class);
    final MemberRepository members=mock(MemberRepository.class);
    final AuthService auth=mock(AuthService.class);
    final MembershipService service=new MembershipService(db,orgs,members,auth);
    @BeforeEach void setup(){
        var org=new Organization(1L,"Fixture","FACTORY");org.id=20L;org.status="ACTIVE";
        when(orgs.findByIdForUpdate(20L)).thenReturn(Optional.of(org));
    }
    private void allow(String code){when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,code,null,20L,2L)).thenReturn(true);}
    private void target(String role){when(db.queryForList(contains("select om.role,om.status"),eq(20L),eq(3L))).thenReturn(List.of(Map.of("role",role,"status","ACTIVE")));}
    private void forbidden(org.junit.jupiter.api.function.Executable action){assertEquals(403,assertThrows(ResponseStatusException.class,action).getStatusCode().value());}
    @Test void memberReadIsRequired(){forbidden(()->service.listMembers(20,2,0,20));verify(db).queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"MEMBER_READ",null,20L,2L);}
    @Test void techInviteNeedsPermission(){forbidden(()->service.invite(20,2,"tech@example.invalid","TECHNICIAN"));verify(db).queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"TECHNICIAN_INVITE",null,20L,2L);}
    @Test void techInviteDoesNotAuthorizeUserInvite(){allow("TECHNICIAN_INVITE");forbidden(()->service.invite(20,2,"user@example.invalid","USER"));}
    @Test void techManagerCannotRemoveAdmin(){allow("TECHNICIAN_MANAGE");target("ADMIN");forbidden(()->service.deactivate(20,2,3));verifyNoInteractions(auth);verify(db,never()).update(anyString(),any(Object[].class));}
    @Test void techManagerCannotRemoveFactoryUser(){allow("TECHNICIAN_MANAGE");target("USER");forbidden(()->service.deactivate(20,2,3));verifyNoInteractions(auth);}
    @Test void techManagerCannotChangeRoles(){allow("TECHNICIAN_MANAGE");forbidden(()->service.changeRole(20,2,3,"ADMIN"));verifyNoInteractions(auth);}
    @Test void technicianMayLeaveWithoutAdminGrant(){target("TECHNICIAN");assertEquals("INACTIVE",service.deactivate(20,3,3).get("status"));verify(auth).revokeMemberSessions(3L);}
    @Test void revokedIssuerCannotBeUsedToAcceptTechInvite(){
        when(members.findById(3L)).thenReturn(Optional.of(new Member("tech@example.invalid","fixture","Tech",true)));
        when(db.queryForList(contains("select organization_id from invitations"),anyString())).thenReturn(List.of(Map.of("organization_id",20L)));
        when(db.queryForList(contains("select id,email,role,created_by"),anyString(),eq(20L))).thenReturn(List.of(Map.of("id",40L,"email","tech@example.invalid","role","TECHNICIAN","created_by",2L)));
        forbidden(()->service.accept(3,"token"));verifyNoInteractions(auth);verify(db,never()).update(anyString(),any(Object[].class));
    }
}
