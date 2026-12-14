package com.fixops.workorder.booking.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Immutable booking confirmation proof. Not a viewer authorization endpoint. */
@RestController
@RequestMapping("/internal/notifications/bookings")
public class InternalNotificationBookingEventController {
    private final JdbcTemplate db;
    private final String key;
    public InternalNotificationBookingEventController(JdbcTemplate db,
        @Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key){this.db=db;this.key=key;}
    public record Check(Long resourceId,Long organizationId,Long complexId,Long locationId,
        Long workOrderId,Long requesterMemberId,Long requesterOccupancyVersion,
        Long requesterHomeLocationId,String eventId,String occurredAt) {}
    @PostMapping("/event-check")
    public Check check(@RequestHeader(value="Authorization",required=false) String bearer,@RequestBody Check r){
        if(key==null||key.length()<43||key.startsWith("REPLACE_")||bearer==null||!MessageDigest.isEqual(
            ("Bearer "+key).getBytes(StandardCharsets.UTF_8),bearer.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(r==null||!positive(r.resourceId())||!positive(r.organizationId())||!positive(r.locationId())
            ||!positive(r.workOrderId())||!positive(r.requesterMemberId())
            ||(r.complexId()!=null&&!positive(r.complexId()))||(r.requesterOccupancyVersion()==null)!=(r.requesterHomeLocationId()==null)
            ||(r.requesterOccupancyVersion()!=null&&(!positive(r.requesterOccupancyVersion())||!positive(r.requesterHomeLocationId())
                ||r.complexId()==null||!r.locationId().equals(r.requesterHomeLocationId()))))throw invalid();
        UUID event; Instant time;
        try {event=UUID.fromString(r.eventId());time=Instant.parse(r.occurredAt());
            if(!event.toString().equals(r.eventId())||!time.toString().equals(r.occurredAt()))throw invalid();
        }catch(IllegalArgumentException|NullPointerException|java.time.format.DateTimeParseException ex){throw invalid();}
        if(!Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM booking_notification_event_proofs e
              JOIN maintenance_schedule s ON s.id=e.schedule_id AND s.work_order_id=e.work_order_id
                AND s.requested_by=e.requester_member_id
              JOIN work_order w ON w.id=e.work_order_id AND w.organization_id=e.organization_id
                AND w.complex_id IS NOT DISTINCT FROM e.complex_id AND w.location_id=e.location_id
              WHERE e.event_id=? AND e.schedule_id=? AND e.organization_id=?
              AND e.complex_id IS NOT DISTINCT FROM CAST(? AS bigint) AND e.location_id=?
              AND e.work_order_id=? AND e.requester_member_id=? AND e.occurred_at=?
              AND e.requester_occupancy_version IS NOT DISTINCT FROM CAST(? AS bigint)
              AND e.requester_home_location_id IS NOT DISTINCT FROM CAST(? AS bigint)
              AND ((e.requester_occupancy_version IS NULL AND NOT EXISTS(SELECT 1 FROM report r WHERE r.work_order_id=w.id
                 AND r.reported_by=s.requested_by AND r.reporter_occupancy_version IS NOT NULL))
                OR (e.requester_occupancy_version IS NOT NULL AND w.booking_owner_role='USER' AND EXISTS(
                 SELECT 1 FROM report r WHERE r.work_order_id=w.id AND r.reported_by=s.requested_by
                 AND r.organization_id=w.organization_id AND r.complex_id=w.complex_id AND r.location_id=w.location_id
                 AND r.reporter_occupancy_version=e.requester_occupancy_version AND r.reporter_home_location_id=e.requester_home_location_id
                 AND w.location_id=e.requester_home_location_id))))
            """,Boolean.class,event,r.resourceId(),r.organizationId(),r.complexId(),r.locationId(),
            r.workOrderId(),r.requesterMemberId(),java.sql.Timestamp.from(time),r.requesterOccupancyVersion(),r.requesterHomeLocationId())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        return r;
    }
    private static boolean positive(Long id){return id!=null&&id>0;}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");}
}
