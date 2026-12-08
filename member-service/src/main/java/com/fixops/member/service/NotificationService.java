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
    private static final String SCOPE = "member_id=? AND organization_id=? AND complex_id IS NOT DISTINCT FROM CAST(? AS bigint)";
    public record Page(List<Map<String,Object>> items, String nextCursor) {}
    @Transactional(readOnly=true)
    public Page list(long member, long organization, Long complex, Long before, int size, boolean unread) {
        var rows = db.queryForList("""
            SELECT CAST(id AS text) AS id, event_type, CAST(resource_id AS text) AS resource_id,
                   created_at, read_at
            FROM visible_member_notifications WHERE
            """ + SCOPE + " AND (CAST(? AS bigint) IS NULL OR id < CAST(? AS bigint))"
            + (unread ? " AND read_at IS NULL" : "") + " ORDER BY id DESC LIMIT ?",
            member, organization, complex, before, before, size+1);
        boolean more = rows.size()>size;
        var items = List.copyOf(rows.subList(0,Math.min(size,rows.size())));
        return new Page(items, more ? (String)items.getLast().get("id") : null);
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
}
