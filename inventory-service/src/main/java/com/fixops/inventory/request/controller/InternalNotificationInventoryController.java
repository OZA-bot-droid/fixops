package com.fixops.inventory.request.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/notifications/inventory")
public class InternalNotificationInventoryController {
    private final JdbcTemplate db;
    private final String key;
    public InternalNotificationInventoryController(JdbcTemplate db,@Value("${INVENTORY_NOTIFICATION_INTERNAL_KEY:}") String key){this.db=db;this.key=key;}
    public record Check(Long resourceId,Long organizationId,Long complexId,Long locationId,Long requesterMemberId,String status){}
    @PostMapping("/check")
    public Check check(@RequestHeader(value="Authorization",required=false) String authorization,@RequestBody Check r){
        if(key.length()<43||authorization==null||!MessageDigest.isEqual(("Bearer "+key).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        // part_request does not persist complex/location: never certify caller-supplied context.
        if(r==null||!positive(r.resourceId())||!positive(r.organizationId())||!positive(r.requesterMemberId())
            ||r.complexId()!=null||r.locationId()!=null||r.status()==null||!Set.of("REQUESTED","APPROVED","REJECTED").contains(r.status()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");
        if(!Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from part_request where id=? and organization_id=? and requested_by=? and status=?
              and (status='REQUESTED' or decided_at is not null))
            """,Boolean.class,r.resourceId(),r.organizationId(),r.requesterMemberId(),r.status())))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        return r;
    }
    private static boolean positive(Long value){return value!=null&&value>0;}
}
