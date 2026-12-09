package com.fixops.member.service;

import com.fixops.member.model.Member;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdAuthenticationPolicyTest {
    @Test void existingPersonalAccountsRemainEligible() {
        Member member = new Member("person@example.com","hash","Person",true);
        assertEquals("PERSONAL",member.accountType);
        assertNull(member.loginId);
        assertFalse(member.mustChangePassword);
        assertDoesNotThrow(() -> AuthService.requirePersonalAuthentication(member));
    }

    @Test void householdCannotReceiveNormalSessionBeforeActivationAndIsolationAreReady() {
        Member member = new Member(null,"hash","101-1001",false);
        member.accountType = "HOUSEHOLD";
        member.loginId = "hh-101-1001";
        assertEquals(401,assertThrows(ResponseStatusException.class,
            () -> AuthService.requirePersonalAuthentication(member)).getStatusCode().value());
    }
}
