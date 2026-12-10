package com.fixops.member.service;

import java.util.List;
import com.fixops.member.notification.NotificationSignals;
import org.springframework.context.ApplicationEventPublisher;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationService {
    private final JdbcTemplate db;
    private final ApplicationEventPublisher events;
    public NotificationService(JdbcTemplate db, ApplicationEventPublisher events) { this.db = db; this.events = events; }
    private static final String SCOPE = "member_id=? AND organization_id=? AND complex_id IS NOT DISTINCT FROM CAST(? AS bigint) AND occupancy_version IS NULL";
    private static final String HOUSEHOLD_SCOPE = "member_id=? AND organization_id=? AND complex_id=? AND occupancy_version=? AND recipient_home_location_id=?";
    private static Object[] householdArgs(HouseholdAuthorizationService.Scope scope,Object... tail){
        Object[] args=new Object[5+tail.length];
        args[0]=scope.memberId();args[1]=scope.organizationId();args[2]=scope.complexId();
        args[3]=scope.occupancyVersion();args[4]=scope.locationId();
        System.arraycopy(tail,0,args,5,tail.length);
        return args;
    }
    @Transactional(readOnly = true)
    public Page listHousehold(
            HouseholdAuthorizationService.Scope scope,
            Long before,
            int size,
            boolean unread
    ) {
        var rows = db.queryForList("""
        SELECT CAST(n.id AS text) AS id,
               n.event_type,
               CAST(n.resource_id AS text) AS resource_id,
               n.created_at,
               n.read_at
        FROM visible_member_notifications n WHERE
        """ + HOUSEHOLD_SCOPE
                                           + " AND (CAST(? AS bigint) IS NULL OR n.id < CAST(? AS bigint))"
                                           + (unread ? " AND n.read_at IS NULL" : "")
                                           + " ORDER BY n.id DESC LIMIT ?",
                                   householdArgs(scope, before, before, size + 1));

        boolean more = rows.size() > size;

        var items = List.copyOf(
                rows.subList(0, Math.min(size, rows.size()))
        );

        return new Page(
                items,
                more ? (String) items.getLast().get("id") : null
        );
    }
    @Transactional(readOnly=true)
    public long unreadHousehold(HouseholdAuthorizationService.Scope scope){
        return db.queryForObject("SELECT count(*) FROM visible_member_notifications WHERE "+HOUSEHOLD_SCOPE+" AND read_at IS NULL",Long.class,householdArgs(scope));
    }
    public record Page(List<Map<String,Object>> items, String nextCursor) {}
    @Transactional(readOnly = true)
    public Page list(
            long member,
            long organization,
            Long complex,
            Long before,
            int size,
            boolean unread
    ) {
        var rows = db.queryForList("""
        SELECT CAST(n.id AS text) AS id,
               n.event_type,
               CAST(n.resource_id AS text) AS resource_id,
               n.created_at,
               n.read_at
        FROM visible_member_notifications n WHERE
        """ + SCOPE
                                           + " AND (CAST(? AS bigint) IS NULL OR n.id < CAST(? AS bigint))"
                                           + (unread ? " AND n.read_at IS NULL" : "")
                                           + " ORDER BY n.id DESC LIMIT ?",
                                   member, organization, complex, before, before, size + 1);

        boolean more = rows.size() > size;

        var items = List.copyOf(
                rows.subList(0, Math.min(size, rows.size()))
        );

        return new Page(
                items,
                more ? (String) items.getLast().get("id") : null
        );
    }
    @Transactional(readOnly=true)
    public long unread(long member, long organization, Long complex) {
        return db.queryForObject("SELECT count(*) FROM visible_member_notifications WHERE " + SCOPE + " AND read_at IS NULL", Long.class, member, organization, complex);
    }
    @Transactional
    public int markAllRead(long member, long organization, Long complex) {
        int changed = db.update("""
            UPDATE member_notifications n SET read_at=GREATEST(now(),n.created_at)
            WHERE n.read_at IS NULL AND n.id IN (SELECT id FROM visible_member_notifications WHERE
            """ + SCOPE + " AND read_at IS NULL)", member, organization, complex);
        if(changed>0) events.publishEvent(new NotificationSignals.Changed(member));
        return changed;
    }
    @Transactional
    public void markRead(long member, long organization, Long complex, long id) {
        int changed = db.update("""
            UPDATE member_notifications n SET read_at=COALESCE(n.read_at,now())
            WHERE n.id IN (SELECT id FROM visible_member_notifications WHERE
            """ + SCOPE + " AND id=?)", member, organization, complex, id);
        if(changed==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        events.publishEvent(new NotificationSignals.Changed(member));
    }

    @Transactional
    public int markAllReadHousehold(HouseholdAuthorizationService.Scope scope,java.util.UUID sid){
        lockHousehold(scope,sid);
        int changed=db.update("""
            UPDATE member_notifications n SET read_at=GREATEST(now(),n.created_at)
            WHERE n.read_at IS NULL AND n.id IN (SELECT id FROM visible_member_notifications WHERE
            """+HOUSEHOLD_SCOPE+" AND read_at IS NULL)",householdArgs(scope));
        if(changed>0)events.publishEvent(new NotificationSignals.Changed(scope.memberId(),scope.occupancyVersion()));
        return changed;
    }
    @Transactional
    public void markReadHousehold(HouseholdAuthorizationService.Scope scope,java.util.UUID sid,long id){
        lockHousehold(scope,sid);
        int changed=db.update("""
            UPDATE member_notifications n SET read_at=COALESCE(n.read_at,GREATEST(now(),n.created_at))
            WHERE n.id IN (SELECT id FROM visible_member_notifications WHERE
            """+HOUSEHOLD_SCOPE+" AND id=?)",householdArgs(scope,id));
        if(changed==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        events.publishEvent(new NotificationSignals.Changed(scope.memberId(),scope.occupancyVersion()));
    }
    @org.springframework.beans.factory.annotation.Autowired
    private HouseholdAuthorizationService households;
    private void lockHousehold(HouseholdAuthorizationService.Scope scope,java.util.UUID sid){
        // Same member lock as household reset and ingress; check authoritative session again inside transaction.
        db.queryForList("select id from members where id=? for update",scope.memberId());
        if(!scope.equals(households.requireSession(scope.memberId(),sid,scope.occupancyVersion())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
    }
}
