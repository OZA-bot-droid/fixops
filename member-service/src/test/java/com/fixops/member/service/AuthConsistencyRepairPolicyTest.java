package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.fixops.member.service.AuthConsistencyRepair.*;
class AuthConsistencyRepairPolicyTest {
    private State active(){return new State(1,false,false,true,true);}
    @Test void missingEligible(){assertTrue(eligible("ACTIVE_REDIS_MISSING",active()));}
    @Test void ownerMismatchEligible(){assertTrue(eligible("REDIS_OWNER_MISMATCH",active()));}
    @Test void newSessionProtected(){assertFalse(eligible("ACTIVE_REDIS_MISSING",new State(1,false,false,false,true)));}
    @Test void nearExpiryProtected(){assertFalse(eligible("ACTIVE_REDIS_MISSING",new State(1,false,false,true,false)));}
    @Test void revokedEligible(){assertTrue(eligible("REVOKED_REDIS_ACTIVE",new State(1,true,false,true,true)));}
    @Test void activeNotRevoked(){assertFalse(eligible("REVOKED_REDIS_ACTIVE",active()));}
    @Test void expiredEligible(){assertTrue(eligible("EXPIRED_REDIS_ACTIVE",new State(1,false,true,true,false)));}
    @Test void activeNotExpired(){assertFalse(eligible("EXPIRED_REDIS_ACTIVE",active()));}
    @Test void orphanNotSupported(){assertFalse(supports("REDIS_ORPHAN"));assertFalse(eligible("REDIS_ORPHAN",active()));}
    @Test void tokenAnomalyNotSupported(){assertFalse(supports("ACTIVE_TOKEN_COUNT"));}
}
