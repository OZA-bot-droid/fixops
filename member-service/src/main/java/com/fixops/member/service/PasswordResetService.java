package com.fixops.member.service;

import com.fixops.member.repo.MemberRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.*;

@Service
public class PasswordResetService {
    private final MemberRepository members;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final PasswordEncoder encoder;
    private final VerificationDelivery delivery;
    private final AuthService auth;
    private final VerificationService verification;
    private final SecureRandom random = new SecureRandom();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L,
        TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(64), new ThreadPoolExecutor.AbortPolicy());

    public PasswordResetService(MemberRepository members, JdbcTemplate db, TransactionTemplate tx,
                                PasswordEncoder encoder, VerificationDelivery delivery, AuthService auth, VerificationService verification) {
        this.members = members; this.db = db; this.tx = tx; this.encoder = encoder;
        this.delivery = delivery; this.auth = auth; this.verification = verification;
    }
    @PreDestroy void shutdown() { worker.shutdownNow(); }
    private static String hash(String input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(input.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }
    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
    }
    // Account lookup and delivery occur off the request thread.
    public void request(String email) {
        if (!delivery.passwordResetEnabled())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE");
        try { worker.execute(() -> issueAndSend(normalize(email))); }
        catch (RejectedExecutionException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE");
        }
    }
    private void issueAndSend(String email) {
        try {
            tx.executeWithoutResult(status -> {
                var member = members.lockByEmail(email).orElse(null);
                if (member == null || !member.emailVerified) return;
                var challenge = verification.issue(member.id, "PASSWORD_RESET", member.email);
                db.update("delete from password_reset_tokens where member_id=?", member.id);
                // A domain-separated challenge marker cannot be used as a reset token.
                db.update("insert into password_reset_tokens(member_id,token_hash,password_fingerprint,expires_at) values (?,?,?,now()+interval '5 minutes')",
                    member.id, hash("challenge:" + challenge.challengeId()), hash(member.passwordHash));
            });
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(getClass()).warn("Password reset issue failed: {}", ex.getClass().getSimpleName());
        }
    }
    public String verify(String email, String code) {
        if (!code.matches("[0-9]{6}")) throw invalid();
        String result = tx.execute(status -> {
            var member = members.lockByEmail(normalize(email)).orElse(null);
            if (member == null || !member.emailVerified) return null;
            var rows = db.queryForList("select id from verification_challenges where member_id=? and purpose='PASSWORD_RESET' and consumed_at is null and expires_at>now() order by created_at desc limit 1", member.id);
            if (rows.isEmpty()) return null;
            UUID challenge = (UUID) rows.getFirst().get("id");
            Long eligible = db.queryForObject("select count(*) from password_reset_tokens where member_id=? and token_hash=? and password_fingerprint=? and expires_at>now()", Long.class,
                member.id, hash("challenge:" + challenge), hash(member.passwordHash));
            if (eligible == null || eligible != 1L) return null;
            // Return normally on incorrect OTP to commit the attempt counter.
            if (!verification.consume(member.id, "PASSWORD_RESET", challenge, code, member.email)) return null;
            byte[] bytes = new byte[32]; random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            db.update("update password_reset_tokens set token_hash=?, expires_at=now()+interval '5 minutes' where member_id=?", hash("grant:" + token), member.id);
            return token;
        });
        if (result == null) throw invalid();
        return result;
    }
    public void confirm(String email, String token, String password) {
        if (!token.matches("[A-Za-z0-9_-]{43}") || password.isBlank() || password.length() < 12 ||
                password.getBytes(StandardCharsets.UTF_8).length > 72) throw invalid();
        tx.executeWithoutResult(status -> {
            var member = members.lockByEmail(normalize(email)).orElseThrow(PasswordResetService::invalid);
            if (!member.emailVerified) throw invalid();
            int consumed = db.update("delete from password_reset_tokens where member_id=? and token_hash=? and password_fingerprint=? and expires_at>now()",
                member.id, hash("grant:" + token), hash(member.passwordHash));
            if (consumed != 1 || encoder.matches(password, member.passwordHash)) throw invalid();
            member.passwordHash = encoder.encode(password);
            members.saveAndFlush(member);
            auth.revokeMemberSessions(member.id);
            db.update("delete from password_reset_tokens where member_id=?", member.id);
        });
    }
}
