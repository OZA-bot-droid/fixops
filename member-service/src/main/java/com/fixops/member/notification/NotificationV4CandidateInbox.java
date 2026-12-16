package com.fixops.member.notification;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staged Member-local candidates only. Never use candidate counts or rows as a
 * public authorization decision. Scope must originate from trusted auth context.
 * Existing NotificationService, public view and household path remain unchanged.
 */
@Repository
class NotificationV4CandidateInbox {
    static final int MAX_PAGE = 100;
    private final NamedParameterJdbcTemplate db;
    private final ApplicationEventPublisher signals;

    NotificationV4CandidateInbox(JdbcTemplate jdbc, ApplicationEventPublisher signals) {
        this.db = new NamedParameterJdbcTemplate(jdbc);
        this.signals = signals;
    }

    record Scope(long memberId, long membershipId, long organizationId, Long selectedComplexId) {
        Scope {
            if (memberId <= 0 || membershipId <= 0 || organizationId <= 0
                || (selectedComplexId != null && selectedComplexId <= 0)) {
                throw new IllegalArgumentException("INVALID_NOTIFICATION_SCOPE");
            }
        }
    }

    record Row(long id, UUID eventId, String eventType, long resourceId,
               Long complexId, Long locationId, Instant createdAt, Instant readAt, String resourceName) {
        Row(long id,UUID eventId,String eventType,long resourceId,Long complexId,Long locationId,Instant createdAt,Instant readAt){
            this(id,eventId,eventType,resourceId,complexId,locationId,createdAt,readAt,null);
        }
        Row withResourceName(String name){return new Row(id,eventId,eventType,resourceId,complexId,locationId,createdAt,readAt,name);}
        boolean sameIdentity(Row other) {
            return other != null && id == other.id && eventId.equals(other.eventId)
                && eventType.equals(other.eventType) && resourceId == other.resourceId
                && Objects.equals(complexId, other.complexId) && Objects.equals(locationId, other.locationId);
        }
    }

    // An organization-wide inventory row is not an arbitrary null-complex row.
    // A selected building complex must be currently managed and accessible to
    // this membership. An explicit organization-only inbox is admin-only.
    private static final String SCOPE = """
        v.member_id=:member AND v.recipient_membership_id=:membership
        AND v.organization_id=:organization
        AND EXISTS (SELECT 1 FROM organizations o WHERE o.id=v.organization_id AND o.status='ACTIVE'
          AND ((o.kind='FACTORY' AND CAST(:complex AS bigint) IS NULL)
            OR (o.kind='BUILDING' AND (
              (CAST(:complex AS bigint) IS NULL AND v.recipient_role='ADMIN'
                AND v.event_type IN ('INVENTORY_REQUESTED','INVENTORY_REQUEST_DECIDED'))
              OR (CAST(:complex AS bigint) IS NOT NULL AND EXISTS (
                SELECT 1 FROM member_complex_access a
                JOIN complex_managements cm ON cm.complex_id=a.complex_id
                  AND cm.organization_id=o.id AND cm.status='ACTIVE'
                JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
                WHERE a.organization_member_id=v.recipient_membership_id
                  AND a.complex_id=CAST(:complex AS bigint) AND a.status='ACTIVE'
                  AND a.access_scope=v.recipient_role))))))
        AND ((v.event_type IN ('ASSET_REGISTERED','BOOKING_CONFIRMED')
                AND v.complex_id IS NOT DISTINCT FROM CAST(:complex AS bigint))
          OR (v.event_type IN ('INVENTORY_REQUESTED','INVENTORY_REQUEST_DECIDED')
                AND v.complex_id IS NULL AND v.location_id IS NULL))
        """;
    private static final String SELECT = """
        SELECT v.id,v.event_id,v.event_type,v.resource_id,v.complex_id,v.location_id,v.created_at,v.read_at
        FROM candidate_notification_v4_visibility v WHERE
        """;
    private static final String ASSET = " AND v.event_type='ASSET_REGISTERED' AND v.location_id IS NOT NULL";

    private static final String INVENTORY = " AND v.event_type IN ('INVENTORY_REQUESTED','INVENTORY_REQUEST_DECIDED') AND v.complex_id IS NULL AND v.location_id IS NULL";
    List<Row> inventoryCandidates(Scope scope, Long before, int size, boolean unreadOnly) {
        if(size<1||size>MAX_PAGE||(before!=null&&before<=0))throw new IllegalArgumentException("INVALID_NOTIFICATION_PAGE");
        return db.query(SELECT+SCOPE+INVENTORY+(unreadOnly?" AND v.read_at IS NULL":"")
            +" AND (CAST(:before AS bigint) IS NULL OR v.id<CAST(:before AS bigint)) ORDER BY v.id DESC LIMIT :limit",
            params(scope).addValue("before",before).addValue("limit",size),(rs,i)->map(rs));
    }
    Row findInventory(Scope scope,long id) {
        if(id<=0)throw new IllegalArgumentException("INVALID_NOTIFICATION_ID");
        var rows=db.query(SELECT+SCOPE+INVENTORY+" AND v.id=:id",params(scope).addValue("id",id),(rs,i)->map(rs));
        return rows.isEmpty()?null:rows.getFirst();
    }
    List<Row> candidates(Scope scope, Long before, int size, boolean unreadOnly) {
        return page(scope, before, size, unreadOnly, false);
    }

    List<Row> assetCandidates(Scope scope, Long before, int size, boolean unreadOnly) {
        return page(scope, before, size, unreadOnly, true);
    }

    private List<Row> page(Scope scope, Long before, int size, boolean unreadOnly, boolean assetOnly) {
        if (size < 1 || size > MAX_PAGE || (before != null && before <= 0))
            throw new IllegalArgumentException("INVALID_NOTIFICATION_PAGE");
        var params = params(scope).addValue("before", before).addValue("limit", size);
        return db.query(SELECT + SCOPE + (assetOnly ? ASSET : "")
            + (unreadOnly ? " AND v.read_at IS NULL" : "")
            + " AND (CAST(:before AS bigint) IS NULL OR v.id<CAST(:before AS bigint))"
            + " ORDER BY v.id DESC LIMIT :limit", params, (rs, i) -> map(rs));
    }

    long candidateUnreadCount(Scope scope) {
        return Objects.requireNonNull(db.queryForObject(
            "SELECT count(*) FROM candidate_notification_v4_visibility v WHERE " + SCOPE
                + " AND v.read_at IS NULL", params(scope), Long.class));
    }

    Row findAsset(Scope scope, long id) {
        if (id <= 0) throw new IllegalArgumentException("INVALID_NOTIFICATION_ID");
        var rows = db.query(SELECT + SCOPE + ASSET + " AND v.id=:id",
            params(scope).addValue("id", id), (rs, i) -> map(rs));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /**
     * Only the staged asset read service calls this after current source verification.
     * Recheck local grants and the exact verified identity in the UPDATE itself.
     * A batch never exceeds MAX_PAGE. A failed single read is distinguished from
     * an idempotent read. No arbitrary event-type or raw-ID write entry point.
     */
    @Transactional
    public int markVerifiedAssets(Scope scope, List<Row> verified, boolean single) {
        if (verified.size() > MAX_PAGE || (single && verified.size() != 1))
            throw new IllegalArgumentException("INVALID_NOTIFICATION_BATCH");
        if (verified.isEmpty()) return 0;
        // Match existing ingress/policy lock order, then recheck the live view.
        db.queryForList("SELECT id FROM organizations WHERE id=:organization FOR UPDATE", params(scope));
        if (scope.selectedComplexId() != null)
            db.queryForList("SELECT id FROM apartment_complexes WHERE id=:complex FOR UPDATE", params(scope));
        int changed = 0;
        for (Row row : verified) {
            if (!"ASSET_REGISTERED".equals(row.eventType()) || row.locationId() == null)
                throw new IllegalArgumentException("INVALID_VERIFIED_ASSET");
            var p = params(scope).addValue("id",row.id()).addValue("event",row.eventId())
                .addValue("resource",row.resourceId()).addValue("location",row.locationId());
            int updated = db.update("""
                UPDATE member_notifications n SET read_at=GREATEST(now(),n.created_at)
                WHERE n.id=:id AND n.read_at IS NULL AND EXISTS (
                  SELECT 1 FROM candidate_notification_v4_visibility v WHERE
                """ + SCOPE + ASSET + " AND v.id=n.id AND v.event_id=:event"
                + " AND v.resource_id=:resource AND v.location_id=:location)", p);
            if (single && updated == 0 && !row.sameIdentity(findAsset(scope,row.id())))
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
            changed += updated;
        }
        if (changed > 0) signals.publishEvent(new NotificationSignals.Changed(scope.memberId()));
        return changed;
    }

    @Transactional
    public int markVerifiedInventory(Scope scope, List<Row> verified, boolean single) {
        if (verified.size() > MAX_PAGE || (single && verified.size() != 1))
            throw new IllegalArgumentException("INVALID_NOTIFICATION_BATCH");
        if (verified.isEmpty()) return 0;
        // Match existing ingress/policy lock order, then recheck the live view.
        db.queryForList("SELECT id FROM organizations WHERE id=:organization FOR UPDATE", params(scope));
        if (scope.selectedComplexId() != null)
            db.queryForList("SELECT id FROM apartment_complexes WHERE id=:complex FOR UPDATE", params(scope));
        int changed = 0;
        for (Row row : verified) {
            if (!("INVENTORY_REQUESTED".equals(row.eventType())||"INVENTORY_REQUEST_DECIDED".equals(row.eventType())) || row.locationId()!=null || row.complexId()!=null)
                throw new IllegalArgumentException("INVALID_VERIFIED_INVENTORY");
            var p = params(scope).addValue("id",row.id()).addValue("event",row.eventId())
                .addValue("resource",row.resourceId()).addValue("type",row.eventType());
            int updated = db.update("""
                UPDATE member_notifications n SET read_at=GREATEST(now(),n.created_at)
                WHERE n.id=:id AND n.read_at IS NULL AND EXISTS (
                  SELECT 1 FROM candidate_notification_v4_visibility v WHERE
                """ + SCOPE + INVENTORY + " AND v.id=n.id AND v.event_id=:event"
                + " AND v.resource_id=:resource AND v.event_type=:type)", p);
            if (single && updated == 0 && !row.sameIdentity(findInventory(scope,row.id())))
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
            changed += updated;
        }
        if (changed > 0) signals.publishEvent(new NotificationSignals.Changed(scope.memberId()));
        return changed;
    }

    private static final String BOOKING = " AND v.event_type='BOOKING_CONFIRMED' AND v.location_id IS NOT NULL";
    List<Row> bookingCandidates(Scope scope,Long before,int size,boolean unreadOnly){
        if(size<1||size>MAX_PAGE||(before!=null&&before<=0))throw new IllegalArgumentException("INVALID_NOTIFICATION_PAGE");
        return db.query(SELECT+SCOPE+BOOKING+(unreadOnly?" AND v.read_at IS NULL":"")
            +" AND (CAST(:before AS bigint) IS NULL OR v.id<CAST(:before AS bigint)) ORDER BY v.id DESC LIMIT :limit",
            params(scope).addValue("before",before).addValue("limit",size),(rs,i)->map(rs));
    }
    Row findBooking(Scope scope,long id){
        if(id<=0)throw new IllegalArgumentException("INVALID_NOTIFICATION_ID");
        var rows=db.query(SELECT+SCOPE+BOOKING+" AND v.id=:id",params(scope).addValue("id",id),(rs,i)->map(rs));
        return rows.isEmpty()?null:rows.getFirst();
    }
    @Transactional
    public int markVerifiedBookings(Scope scope,List<Row> verified,boolean single){
        if(verified.size()>MAX_PAGE||(single&&verified.size()!=1))throw new IllegalArgumentException("INVALID_NOTIFICATION_BATCH");
        if(verified.isEmpty())return 0;
        db.queryForList("SELECT id FROM organizations WHERE id=:organization FOR UPDATE",params(scope));
        if(scope.selectedComplexId()!=null)db.queryForList("SELECT id FROM apartment_complexes WHERE id=:complex FOR UPDATE",params(scope));
        int changed=0;
        for(Row row:verified){
            if(!"BOOKING_CONFIRMED".equals(row.eventType())||row.locationId()==null||!Objects.equals(row.complexId(),scope.selectedComplexId()))
                throw new IllegalArgumentException("INVALID_VERIFIED_BOOKING");
            var p=params(scope).addValue("id",row.id()).addValue("event",row.eventId())
                .addValue("resource",row.resourceId()).addValue("location",row.locationId());
            int updated=db.update("""
                UPDATE member_notifications n SET read_at=GREATEST(now(),n.created_at)
                WHERE n.id=:id AND n.read_at IS NULL AND EXISTS (
                  SELECT 1 FROM candidate_notification_v4_visibility v WHERE
                """+SCOPE+BOOKING+" AND v.id=n.id AND v.event_id=:event AND v.resource_id=:resource AND v.location_id=:location)",p);
            if(single&&updated==0&&!row.sameIdentity(findBooking(scope,row.id())))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
            changed+=updated;
        }
        if(changed>0)signals.publishEvent(new NotificationSignals.Changed(scope.memberId()));
        return changed;
    }

    private static MapSqlParameterSource params(Scope s) {
        return new MapSqlParameterSource().addValue("member",s.memberId())
            .addValue("membership",s.membershipId()).addValue("organization",s.organizationId())
            .addValue("complex",s.selectedComplexId());
    }

    private static Row map(ResultSet rs) throws SQLException {
        var read = rs.getTimestamp("read_at");
        return new Row(rs.getLong("id"),rs.getObject("event_id",UUID.class),rs.getString("event_type"),
            rs.getLong("resource_id"),rs.getObject("complex_id",Long.class),rs.getObject("location_id",Long.class),
            rs.getTimestamp("created_at").toInstant(),read == null ? null : read.toInstant());
    }
}
