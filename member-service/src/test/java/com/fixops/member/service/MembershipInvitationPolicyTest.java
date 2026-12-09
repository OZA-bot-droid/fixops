package com.fixops.member.service;
import com.fixops.member.repo.MemberRepository;
import com.fixops.member.repo.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MembershipInvitationPolicyTest {
    @Test void directJoinRequestIsForbiddenWithoutDatabaseMutation() {
        JdbcTemplate db=mock(JdbcTemplate.class);
        OrganizationRepository orgs=mock(OrganizationRepository.class);
        MemberRepository members=mock(MemberRepository.class);
        AuthService auth=mock(AuthService.class);
        MembershipService service=new MembershipService(db,orgs,members,auth);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.request(1L,2L)).getStatusCode().value());
        verifyNoInteractions(db,orgs,members,auth);
    }
}
