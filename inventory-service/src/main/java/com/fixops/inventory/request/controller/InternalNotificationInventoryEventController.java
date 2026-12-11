package com.fixops.inventory.request.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Immutable transition proof, not viewer authorization. Never expose through Gateway. */
@RestController
@RequestMapping("/internal/notifications/inventory")
public class InternalNotificationInventoryEventController {
    private final JdbcTemplate db;
    private final String key;
    public InternalNotificationInventoryEventController(JdbcTemplate db,
        @Value("${INVENTORY_NOTIFICATION_INTERNAL_KEY:}") String key) {this.db=db;this.key=key;}
    public record Check(Long resourceId,Long organizationId,Long complexId,Long locationId,
        Long requesterMemberId,String status,String eventId,Long actorMemberId,String occurredAt) {}
    @PostMapping("/event-check")
    public Check check(@RequestHeader(value="Authorization",required=false) String authorization,
                       @RequestBody Check r) {
        if(key.length()<43||key.startsWith("REPLACE_")||authorization==null||!MessageDigest.isEqual(
            ("Bearer "+key).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(r==null||!positive(r.resourceId())||!positive(r.organizationId())||!positive(r.requesterMemberId())
            ||!positive(r.actorMemberId())||r.complexId()!=null||r.locationId()!=null
            ||r.status()==null||!java.util.Set.of("REQUESTED","APPROVED","REJECTED").contains(r.status()))throw invalid();
        UUID event; Instant time;
        try {event=UUID.fromString(r.eventId());time=Instant.parse(r.occurredAt());
            if(!event.toString().equals(r.eventId())||!time.toString().equals(r.occurredAt()))throw invalid();
        } catch(IllegalArgumentException|NullPointerException|java.time.format.DateTimeParseException ex){throw invalid();}
        String type="REQUESTED".equals(r.status())?"INVENTORY_REQUESTED":"INVENTORY_REQUEST_DECIDED";
        String decision="REQUESTED".equals(r.status())?null:r.status();
        if(!Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM inventory_notification_outbox e
              JOIN part_request p ON p.id=e.request_id AND p.organization_id=e.organization_id
                AND p.requested_by=e.requester_member_id
              WHERE e.event_id=? AND e.request_id=? AND e.organization_id=?
              AND e.requester_member_id=? AND e.actor_member_id=? AND e.event_type=?
              AND e.decision IS NOT DISTINCT FROM CAST(? AS varchar) AND e.occurred_at=?)
            """,Boolean.class,event,r.resourceId(),r.organizationId(),r.requesterMemberId(),
            r.actorMemberId(),type,decision,java.sql.Timestamp.from(time))))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        return r;
    }
    private static boolean positive(Long id){return id!=null&&id>0;}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");}
}
