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

/** Account-scoped inbox; never grants organization membership. */
@Service
public class OrganizationNotificationInbox {
    private final JdbcTemplate db;
    private final NotificationV4ReceiptService receipts;
    private final ApplicationEventPublisher signals;
    private final AuthSessionCache sessions;
    private final boolean enabled;
    public OrganizationNotificationInbox(JdbcTemplate db,NotificationV4ReceiptService receipts,ApplicationEventPublisher signals,AuthSessionCache sessions,
        @Value("${FIXOPS_V4_ORGANIZATION_ENABLED:false}") boolean enabled){this.db=db;this.receipts=receipts;this.signals=signals;this.sessions=sessions;this.enabled=enabled;}
    static boolean lifecycle(NotificationEventV4Decoder.Type t){return t==NotificationEventV4Decoder.Type.ORGANIZATION_REQUESTED||t==NotificationEventV4Decoder.Type.ORGANIZATION_APPROVED||t==NotificationEventV4Decoder.Type.ORGANIZATION_REJECTED;}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    @Transactional
    public void receive(NotificationEventV4Decoder.Event e){
        if(!enabled||e==null||!lifecycle(e.type())||!(e.subject() instanceof NotificationEventV4Decoder.Empty)
            ||e.organizationId()!=e.resourceId()||e.complexId()!=null||e.locationId()!=null||e.operationId()!=null||e.actorMemberId()==null)
            throw new IllegalArgumentException("V4_ORGANIZATION_NOT_ADMITTED");
        db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",e.organizationId());
        var proof=db.queryForList("""
            SELECT o.applicant_member_id FROM organization_notification_outbox o
            JOIN organizations g ON g.id=o.organization_id AND g.applicant_id=o.applicant_member_id
            WHERE o.event_id=? AND o.organization_id=? AND o.actor_member_id=? AND o.event_type=? AND o.occurred_at=?
              AND ((o.event_type='ORGANIZATION_REQUESTED' AND o.actor_member_id=g.applicant_id AND o.occurred_at=g.created_at)
                OR (o.event_type='ORGANIZATION_APPROVED' AND g.status='ACTIVE' AND g.reviewed_by=o.actor_member_id AND g.reviewed_at=o.occurred_at)
                OR (o.event_type='ORGANIZATION_REJECTED' AND g.status='REJECTED' AND g.reviewed_by=o.actor_member_id AND g.reviewed_at=o.occurred_at))
            """,Long.class,e.eventId(),e.organizationId(),e.actorMemberId(),e.type().name(),java.sql.Timestamp.from(e.occurredAt()));
        if(proof.size()!=1)throw new IllegalArgumentException("V4_SOURCE_NOT_VERIFIED");
        if(receipts.claim(e)==NotificationV4ReceiptService.Claim.DUPLICATE)return;
        boolean requested=e.type()==NotificationEventV4Decoder.Type.ORGANIZATION_REQUESTED;
        var targets=requested?db.queryForList("SELECT id FROM members WHERE account_type='PERSONAL' AND email_verified AND platform_admin ORDER BY id FOR UPDATE",Long.class):
            db.queryForList("SELECT id FROM members WHERE id=? AND account_type='PERSONAL' AND email_verified AND NOT platform_admin FOR UPDATE",Long.class,proof.getFirst());
        for(long target:targets){
            int n=db.update("INSERT INTO organization_notifications(event_id,recipient_member_id) VALUES (?,?) ON CONFLICT DO NOTHING",e.eventId(),target);
            if(n>0)signals.publishEvent(new NotificationSignals.Changed(target));
        }
    }
    private record Viewer(long member,boolean platform) {}
    private Viewer actor(JwtAuthenticationToken auth){
        if(!enabled)throw missing();
        try {
            var t=auth.getToken();long member=Long.parseLong(t.getSubject());
            if(member<=0||!"PERSONAL".equals(t.getClaims().getOrDefault("account_type","PERSONAL"))||t.hasClaim("occupancy_version")
                ||t.getExpiresAt()==null||!t.getExpiresAt().isAfter(Instant.now())||!sessions.isActive(UUID.fromString(t.getClaimAsString("sid")),member))throw denied();
            var roles=db.queryForList("SELECT platform_admin FROM members WHERE id=? AND account_type='PERSONAL' AND email_verified",Boolean.class,member);
            if(roles.size()!=1)throw denied();
            return new Viewer(member,roles.getFirst());
        }catch(IllegalArgumentException|NullPointerException ex){throw denied();}
    }
    private static final String VISIBLE="""
        SELECT n.id,o.organization_id,o.event_type,g.name AS resource_name,n.created_at,n.read_at FROM organization_notifications n
        JOIN organization_notification_outbox o ON o.event_id=n.event_id
        JOIN organizations g ON g.id=o.organization_id AND g.applicant_id=o.applicant_member_id
        JOIN members m ON m.id=n.recipient_member_id AND m.account_type='PERSONAL' AND m.email_verified
        WHERE n.recipient_member_id=? AND ((m.platform_admin AND o.event_type='ORGANIZATION_REQUESTED')
          OR (NOT m.platform_admin AND g.applicant_id=m.id AND o.event_type IN ('ORGANIZATION_APPROVED','ORGANIZATION_REJECTED')))
        """;
    public NotificationService.Page list(JwtAuthenticationToken auth,Long before,int size,boolean unread){
        var viewer=actor(auth);long member=viewer.member();if(size<1||size>20||(before!=null&&before<=0))throw invalid();
        var rows=db.queryForList("SELECT CAST(id AS text) AS id,event_type,CAST(organization_id AS text) AS resource_id,resource_name,created_at,read_at FROM ("+VISIBLE+") v WHERE (CAST(? AS bigint) IS NULL OR id<CAST(? AS bigint))"+(unread?" AND read_at IS NULL":"")+" ORDER BY v.id DESC LIMIT ?",member,before,before,size+1);
        var result=List.copyOf(rows.subList(0,Math.min(size,rows.size())));if(!viewer.equals(actor(auth)))throw denied();
        return new NotificationService.Page(result,rows.size()>size?(String)result.getLast().get("id"):null);
    }
    public long count(JwtAuthenticationToken auth){var viewer=actor(auth);long member=viewer.member();long n=db.queryForObject("SELECT count(*) FROM ("+VISIBLE+") v WHERE read_at IS NULL",Long.class,member);if(!viewer.equals(actor(auth)))throw denied();return n;}
    @Transactional
    public int read(JwtAuthenticationToken auth,Long id){
        var viewer=actor(auth);long member=viewer.member();db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE",member);if(!viewer.equals(actor(auth)))throw denied();
        if(id!=null&&id<=0)throw invalid();
        if(id!=null&&!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM ("+VISIBLE+") v WHERE id=?)",Boolean.class,member,id)))throw missing();
        int n=id==null?db.update("UPDATE organization_notifications SET read_at=GREATEST(now(),created_at) WHERE read_at IS NULL AND id IN (SELECT id FROM ("+VISIBLE+") v)",member):
            db.update("UPDATE organization_notifications SET read_at=GREATEST(now(),created_at) WHERE read_at IS NULL AND id IN (SELECT id FROM ("+VISIBLE+") v WHERE id=?)",member,id);
        if(n>0)signals.publishEvent(new NotificationSignals.Changed(member));return n;
    }
}
