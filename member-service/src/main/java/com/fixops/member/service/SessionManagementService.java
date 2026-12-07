package com.fixops.member.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

/** Audit and database revocation participate in the same transaction. */
@Service
public class SessionManagementService {
    private final AuthService auth;
    private final JdbcTemplate db;

    public SessionManagementService(AuthService auth, JdbcTemplate db) {
        this.auth = auth;
        this.db = db;
    }

    @Transactional
    public int revokeOne(Long memberId, UUID currentSid, String cookie, UUID targetSid) {
        UUID revoked = auth.revokeOtherSession(memberId, currentSid, cookie, targetSid);
        audit(memberId, revoked, "SESSION_REVOKE_OTHER");
        return 1;
    }

    @Transactional
    public int revokeOthers(Long memberId, UUID currentSid, String cookie) {
        var revoked = auth.revokeOtherSessions(memberId, currentSid, cookie);
        for (UUID sid : revoked) audit(memberId, sid, "SESSION_REVOKE_OTHERS");
        return revoked.size();
    }

    private void audit(Long memberId, UUID sid, String operation) {
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id) values (?,?,?,?)",
                memberId, operation, "auth_session", sid.toString());
    }
}
