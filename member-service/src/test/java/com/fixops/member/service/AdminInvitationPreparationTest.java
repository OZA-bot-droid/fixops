package com.fixops.member.service;

import com.fixops.member.model.Member;
import com.fixops.member.model.Organization;
import com.fixops.member.repo.MemberRepository;
import com.fixops.member.repo.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AdminInvitationPreparationTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final OrganizationRepository orgs=mock(OrganizationRepository.class);
    private final MemberRepository members=mock(MemberRepository.class);
    private final AuthService auth=mock(AuthService.class);
    private final MembershipService service=new MembershipService(db,orgs,members,auth);
    private static final long ORG=20L, OWNER=1L, TARGET=2L, INVITE=40L;
    private static final String EMAIL="target@example.invalid", TOKEN="fixture-token";
    private void org(){
        var o=new Organization(OWNER,"Fixture","FACTORY");o.id=ORG;o.status="ACTIVE";
        when(orgs.findByIdForUpdate(ORG)).thenReturn(Optional.of(o));
    }
    private void owner(){
        when(db.queryForObject(contains("organization_admin_owners own"),eq(Boolean.class),eq(ORG),eq(OWNER))).thenReturn(true);
    }
    private void invitee(){
        when(members.findById(TARGET)).thenReturn(Optional.of(new Member(EMAIL,"fixture","Target",true)));
        when(db.queryForList(contains("select organization_id from invitations"),anyString())).thenReturn(List.of(Map.of("organization_id",ORG)));
        when(db.queryForList(contains("select id,email,role,created_by"),anyString(),eq(ORG))).thenReturn(List.of(Map.of("id",INVITE,"email",EMAIL,"role","ADMIN","created_by",OWNER)));
        when(db.queryForObject(contains("account_type='PERSONAL' and email_verified"),eq(Boolean.class),eq(TARGET),eq(EMAIL))).thenReturn(true);
    }
    @Test void ordinaryAdminCannotInviteAnotherAdmin(){
        org();
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.invite(ORG,OWNER,EMAIL,"ADMIN")).getStatusCode().value());
        verify(db,never()).queryForObject(contains("insert into invitations"),eq(Long.class),any(),any(),any(),any(),any());
    }
    @Test void ownerCannotDuplicateOpenInvitation(){
        org();owner();
        when(db.queryForObject(contains("lower(email)=? and role='ADMIN' and revoked_at is null)"),eq(Boolean.class),eq(ORG),eq(EMAIL))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.invite(ORG,OWNER,EMAIL,"ADMIN")).getStatusCode().value());
    }
    @Test void acceptanceDoesNotCreateMembershipOrRevokeSession(){
        org();owner();invitee();
        when(db.update(contains("update invitations set accepted_at=now(),accepted_by=? where id=? and accepted_at is null"),eq(TARGET),eq(INVITE))).thenReturn(1);
        var result=service.accept(TARGET,TOKEN);
        assertEquals("PENDING_ACTIVATION",result.get("status"));
        assertEquals("ADMIN",result.get("role"));
        verify(db,never()).update(contains("insert into organization_members"),any(),any(),any());
        verifyNoInteractions(auth);
    }
    @Test void acceptanceRechecksIssuerOwnership(){
        org();invitee();
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.accept(TARGET,TOKEN)).getStatusCode().value());
        verifyNoInteractions(auth);
    }
    @Test void revokedOrExpiredTokenCannotBeAccepted(){
        org();invitee();
        when(db.queryForList(contains("select id,email,role,created_by"),anyString(),eq(ORG))).thenReturn(List.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.accept(TARGET,TOKEN)).getStatusCode().value());
        verifyNoInteractions(auth);
    }
    @Test void secondAcceptedAdminInvitationIsRejected(){
        org();owner();invitee();
        when(db.queryForObject(contains("role='ADMIN' and accepted_by=?"),eq(Boolean.class),eq(TARGET))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.accept(TARGET,TOKEN)).getStatusCode().value());
        verifyNoInteractions(auth);
    }
    @Test void targetAlreadyActiveInAnotherOrganizationIsRejected(){
        org();owner();invitee();
        when(db.queryForObject(contains("where member_id=? and status='ACTIVE'"),eq(Boolean.class),eq(TARGET))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.accept(TARGET,TOKEN)).getStatusCode().value());
        verifyNoInteractions(auth);
    }
}
