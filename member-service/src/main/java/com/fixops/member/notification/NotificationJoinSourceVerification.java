package com.fixops.member.notification;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Source verification does not imply eligibility for the active-membership inbox. */
@Component
class NotificationJoinSourceVerification {
    private final JdbcTemplate db;
    NotificationJoinSourceVerification(JdbcTemplate db){this.db=db;}
    boolean verify(NotificationEventV4Decoder.Event e){
        if(e.type()!=NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED
            ||!(e.subject() instanceof NotificationEventV4Decoder.Join s)
            ||e.complexId()!=null||e.locationId()!=null
            ||e.actorMemberId()==null)return false;
        return Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from join_requests
                where id=? and organization_id=? and member_id=?
                and status=? and reviewed_by=? and reviewed_at is not null)
            """,Boolean.class,e.resourceId(),e.organizationId(),s.applicantMemberId(),s.decision(),e.actorMemberId()));
    }
}
