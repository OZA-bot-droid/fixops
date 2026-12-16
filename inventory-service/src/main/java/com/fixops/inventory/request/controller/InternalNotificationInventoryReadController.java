package com.fixops.inventory.request.controller;

import com.fixops.inventory.common.security.InventoryAuthorization;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/notifications/inventory")
public class InternalNotificationInventoryReadController {
    public record Item(UUID eventId,Long resourceId,String eventType) {}
    public record Check(Long memberId,Long organizationId,Long complexId,List<Item> items) {}
    public record Result(Long memberId,Long organizationId,Long complexId,List<Item> verified,Map<String,String> resourceNames) {
        public Result(Long memberId,Long organizationId,Long complexId,List<Item> verified){
            this(memberId,organizationId,complexId,verified,Map.of());
        }
    }
    private final JdbcTemplate db;
    private final InventoryAuthorization auth;
    private final String key;
    public InternalNotificationInventoryReadController(JdbcTemplate db,InventoryAuthorization auth,
        @Value("${INVENTORY_NOTIFICATION_INTERNAL_KEY:}") String key){this.db=db;this.auth=auth;this.key=key;}
    @PostMapping("/read-check-batch")
    public Result check(@RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Notification-Key",required=false) String supplied,@RequestBody Check r){
        if(key.length()<43||key.startsWith("REPLACE_")||supplied==null||!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(r==null||!positive(r.memberId())||!positive(r.organizationId())||(r.complexId()!=null&&!positive(r.complexId()))||r.items()==null||r.items().isEmpty()||r.items().size()>100||new HashSet<>(r.items()).size()!=r.items().size()||r.items().stream().anyMatch(i->i==null||i.eventId()==null||!positive(i.resourceId())||!("INVENTORY_REQUESTED".equals(i.eventType())||"INVENTORY_REQUEST_DECIDED".equals(i.eventType()))))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_BATCH");
        var viewer=auth.requireOperation(bearer,r.organizationId(),r.complexId(),InventoryAuthorization.Operation.PART_REQUEST_READ);
        if(viewer.memberId()!=r.memberId()||viewer.organizationId()!=r.organizationId()||!Objects.equals(viewer.complexId(),r.complexId()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        var ids=r.items().stream().map(Item::eventId).distinct().toArray(UUID[]::new);
        // One query; exact event identity, source ownership and live request ownership.
        var labels=new HashMap<Item,String>();
        var records=db.query(con->{var ps=con.prepareStatement("""
            SELECT e.event_id,e.request_id,e.event_type,p.part_name FROM inventory_notification_outbox e
            JOIN part_request p ON p.id=e.request_id AND p.organization_id=e.organization_id AND p.requested_by=e.requester_member_id
            WHERE e.organization_id=? AND e.event_id=ANY(?) AND
            ((e.event_type='INVENTORY_REQUESTED' AND ?) OR (e.event_type='INVENTORY_REQUEST_DECIDED' AND e.requester_member_id=?))
            """);ps.setLong(1,r.organizationId());ps.setArray(2,con.createArrayOf("uuid",ids));ps.setBoolean(3,viewer.isAdmin());ps.setLong(4,viewer.memberId());return ps;},
            (rs,i)->{
                var item=new Item(rs.getObject(1,UUID.class),rs.getLong(2),rs.getString(3));
                labels.put(item,rs.getString(4));return item;
            });
        var valid=new HashSet<>(records);
        var verified=r.items().stream().filter(valid::contains).toList();
        var names=new LinkedHashMap<String,String>();
        for(var item:verified){var name=labels.get(item);if(name!=null&&!name.isBlank()&&name.length()<=500)names.put(Long.toString(item.resourceId()),name);}
        return new Result(r.memberId(),r.organizationId(),r.complexId(),verified,Map.copyOf(names));
    }
    private static boolean positive(Long value){return value!=null&&value>0;}
}
