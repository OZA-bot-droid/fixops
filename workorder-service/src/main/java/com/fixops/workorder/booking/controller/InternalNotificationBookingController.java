package com.fixops.workorder.booking.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Private service-to-service proof. Never use a user JWT as the service credential. */
@RestController
@RequestMapping("/internal/notifications/bookings")
public class InternalNotificationBookingController {
    private final JdbcTemplate db;
    private final String key;
    public InternalNotificationBookingController(JdbcTemplate db,@Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key){this.db=db;this.key=key;}
    public record Check(Long resourceId,Long organizationId,Long complexId,Long locationId,Long workOrderId,
                        Long requesterMemberId,Long requesterOccupancyVersion,Long requesterHomeLocationId){}
    @PostMapping("/check")
    @Transactional(readOnly=true)
    public ResponseEntity<Check> check(@RequestHeader(value="Authorization",required=false) String authorization,@RequestBody Check r){
        if(key==null||key.length()<43||key.startsWith("REPLACE_")||authorization==null||
            !MessageDigest.isEqual(("Bearer "+key).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(r==null||!positive(r.resourceId())||!positive(r.organizationId())||!positive(r.locationId())
            ||!positive(r.workOrderId())||!positive(r.requesterMemberId())||(r.complexId()!=null&&!positive(r.complexId()))
            ||(r.requesterOccupancyVersion()==null)!=(r.requesterHomeLocationId()==null)
            ||(r.requesterOccupancyVersion()!=null&&(!positive(r.requesterOccupancyVersion())||!positive(r.requesterHomeLocationId())||r.complexId()==null)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");
        // No immutable booking-specific occupancy snapshot exists yet. Fail closed.
        if(r.requesterOccupancyVersion()!=null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        if(!Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from maintenance_schedule s join work_order w on w.id=s.work_order_id
              where s.id=? and w.id=? and w.organization_id=? and w.complex_id is not distinct from cast(? as bigint)
              and w.location_id=? and s.requested_by=? and s.status='CONFIRMED' and s.confirmed_at is not null
              and not exists(select 1 from report r where r.work_order_id=w.id and r.reported_by=s.requested_by
                and r.reporter_occupancy_version is not null))
            """,Boolean.class,r.resourceId(),r.workOrderId(),r.organizationId(),r.complexId(),r.locationId(),r.requesterMemberId())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(r);
    }
    private static boolean positive(Long value){return value!=null&&value>0;}
}
