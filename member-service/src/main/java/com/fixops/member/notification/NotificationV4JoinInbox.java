package com.fixops.member.notification;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.NotificationService;

import java.time.Instant;
import java.util.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationV4JoinInbox {
    private final JdbcTemplate db;
    private final NotificationV4ReceiptService receipts;
    private final ApplicationEventPublisher signals;
    private final AuthSessionCache sessions;
    private final boolean enabled;

    public NotificationV4JoinInbox(
            JdbcTemplate db,
            NotificationV4ReceiptService receipts,
            ApplicationEventPublisher signals,
            AuthSessionCache sessions,
            @Value("${FIXOPS_V4_JOIN_ENABLED:false}") boolean enabled) {
        this.db = db;
        this.receipts = receipts;
        this.signals = signals;
        this.sessions = sessions;

        // Legacy direct-join notifications retired.
        this.enabled = false;
    }

        private static ResponseStatusException missing () {
            return new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        }
        private static ResponseStatusException denied () {
            return new ResponseStatusException(HttpStatus.FORBIDDEN, "ORG_ACCESS_DENIED");
        }
        public boolean enabled () {
            return enabled;
        }
        @Transactional
        public void receive (NotificationEventV4Decoder.Event e){
            if (!enabled || e.type() != NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED || !(e.subject() instanceof NotificationEventV4Decoder.Join s)
                    || e.complexId() != null || e.locationId() != null || e.operationId() != null || e.actorMemberId() == null)
                throw new IllegalArgumentException("V4_JOIN_NOT_ADMITTED");
            // Match both the immutable outbox and the terminal source decision; no role or organization grant.
            if (!Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM member_join_notification_outbox o JOIN join_requests j ON j.id=o.join_request_id
                    WHERE o.event_id=? AND o.join_request_id=? AND o.organization_id=? AND o.applicant_member_id=? AND o.reviewer_member_id=? AND o.decision=? AND o.occurred_at=?
                    AND j.organization_id=o.organization_id AND j.member_id=o.applicant_member_id AND j.status=o.decision AND j.reviewed_by=o.reviewer_member_id AND j.reviewed_at=o.occurred_at)
                    """, Boolean.class, e.eventId(), e.resourceId(), e.organizationId(), s.applicantMemberId(), e.actorMemberId(), s.decision(), java.sql.Timestamp.from(e.occurredAt()))))
                throw new IllegalArgumentException("V4_SOURCE_NOT_VERIFIED");
            db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE", s.applicantMemberId());
            if (receipts.claim(e) == NotificationV4ReceiptService.Claim.DUPLICATE) return;
            int changed = db.update("""
                    INSERT INTO member_join_notifications(event_id,applicant_member_id,join_request_id,organization_id,decision)
                    SELECT ?,id,?,?,? FROM members WHERE id=? AND account_type='PERSONAL' AND email_verified AND NOT platform_admin
                    ON CONFLICT DO NOTHING
                    """, e.eventId(), e.resourceId(), e.organizationId(), s.decision(), s.applicantMemberId());
            if (changed > 0) signals.publishEvent(new NotificationSignals.Changed(s.applicantMemberId()));
        }
        private long actor (JwtAuthenticationToken auth){
            if (!enabled) throw missing();
            try {
                var t = auth.getToken();
                long member = Long.parseLong(t.getSubject());
                if (member <= 0 || !"PERSONAL".equals(t.getClaims().getOrDefault("account_type", "PERSONAL")) || t.hasClaim("occupancy_version")
                        || t.getExpiresAt() == null || !t.getExpiresAt().isAfter(Instant.now()) || !sessions.isActive(UUID.fromString(t.getClaimAsString("sid")), member))
                    throw denied();
                if (!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM members WHERE id=? AND account_type='PERSONAL' AND email_verified AND NOT platform_admin)", Boolean.class, member)))
                    throw denied();
                return member;
            } catch (IllegalArgumentException | NullPointerException e) {
                throw denied();
            }
        }
        private static final String VISIBLE = """
                SELECT n.id,n.join_request_id,n.created_at,n.read_at,n.decision FROM member_join_notifications n
                JOIN join_requests j ON j.id=n.join_request_id AND j.member_id=n.applicant_member_id AND j.organization_id=n.organization_id AND j.status=n.decision
                WHERE n.applicant_member_id=?
                """;
        public NotificationService.Page list (JwtAuthenticationToken auth, Long before,int size, boolean unread){
            long member = actor(auth);
            if (size < 1 || size > 20 || (before != null && before <= 0))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
            var rows = db.queryForList("SELECT CAST(id AS text) AS id,'MEMBER_JOIN_DECIDED' AS event_type,CAST(join_request_id AS text) AS resource_id,created_at,read_at,decision FROM (" + VISIBLE + ") v WHERE (CAST(? AS bigint) IS NULL OR id<CAST(? AS bigint))" + (unread ? " AND read_at IS NULL" : "") + " ORDER BY id DESC LIMIT ?", member, before, before, size + 1);
            var result = List.copyOf(rows.subList(0, Math.min(size, rows.size())));
            actor(auth);
            return new NotificationService.Page(result, rows.size() > size ? (String) result.getLast().get("id") : null);
        }
        public long count (JwtAuthenticationToken auth){
            long member = actor(auth);
            long n = db.queryForObject("SELECT count(*) FROM (" + VISIBLE + ") v WHERE read_at IS NULL", Long.class, member);
            actor(auth);
            return n;
        }
        @Transactional
        public int read (JwtAuthenticationToken auth, Long id){
            long member = actor(auth);
            db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE", member);
            actor(auth);
            if (id != null && id <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
            if (id != null && !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM (" + VISIBLE + ") v WHERE id=?)", Boolean.class, member, id)))
                throw missing();
            int n = id == null ? db.update("UPDATE member_join_notifications SET read_at=GREATEST(now(),created_at) WHERE read_at IS NULL AND id IN (SELECT id FROM (" + VISIBLE + ") v)", member) :
                    db.update("UPDATE member_join_notifications SET read_at=GREATEST(now(),created_at) WHERE read_at IS NULL AND id IN (SELECT id FROM (" + VISIBLE + ") v WHERE id=?)", member, id);
            if (n > 0) signals.publishEvent(new NotificationSignals.Changed(member));
            return n;
        }
    }
