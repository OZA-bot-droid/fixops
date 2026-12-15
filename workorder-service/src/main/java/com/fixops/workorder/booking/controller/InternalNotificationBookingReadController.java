package com.fixops.workorder.booking.controller;

import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Staged viewer ACL: immutable event identity plus live domain authorization. */
@RestController
@RequestMapping("/internal/notifications/bookings")
public class InternalNotificationBookingReadController {
    private final JdbcTemplate db;
    private final MaintenanceScheduleRepository schedules;
    private final WorkOrderRepository orders;
    private final BookingAccessPolicy policy;
    private final String key;
    public InternalNotificationBookingReadController(JdbcTemplate db, MaintenanceScheduleRepository schedules,
        WorkOrderRepository orders, BookingAccessPolicy policy,
        @Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key) {
        this.db=db;this.schedules=schedules;this.orders=orders;this.policy=policy;this.key=key;
    }
    public record Item(UUID eventId,Long resourceId,String eventType) {}
    public record Check(Long memberId,Long organizationId,Long complexId,List<Item> items) {}
    public record Result(Long memberId,Long organizationId,Long complexId,List<Item> verified,Map<String,String> resourceNames) {
        public Result(Long memberId,Long organizationId,Long complexId,List<Item> verified){
            this(memberId,organizationId,complexId,verified,Map.of());
        }
    }
    @PostMapping("/read-check-batch")
    public Result check(@RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Notification-Key",required=false) String supplied,@RequestBody Check r) {
        if(key==null||key.length()<43||key.startsWith("REPLACE_")||supplied==null||!MessageDigest.isEqual(
            key.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))||bearer==null||!bearer.startsWith("Bearer "))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(r==null||!positive(r.memberId())||!positive(r.organizationId())||(r.complexId()!=null&&!positive(r.complexId()))
            ||r.items()==null||r.items().size()>100||new HashSet<>(r.items()).size()!=r.items().size())throw invalid();
        for(var item:r.items())if(item==null||item.eventId()==null||!positive(item.resourceId())||!"BOOKING_CONFIRMED".equals(item.eventType()))throw invalid();
        List<Item> verified=new ArrayList<>();
        var names=new LinkedHashMap<String,String>();
        for(var item:r.items()) {
            var ids=db.queryForList("""
                SELECT e.work_order_id FROM booking_notification_event_proofs e
                JOIN maintenance_schedule s ON s.id=e.schedule_id AND s.work_order_id=e.work_order_id AND s.requested_by=e.requester_member_id
                JOIN work_order w ON w.id=e.work_order_id AND w.organization_id=e.organization_id
                    AND w.complex_id IS NOT DISTINCT FROM e.complex_id AND w.location_id=e.location_id
                WHERE e.event_id=? AND e.schedule_id=? AND e.organization_id=?
                  AND e.complex_id IS NOT DISTINCT FROM CAST(? AS bigint) AND e.requester_member_id=?
                  AND ((e.requester_occupancy_version IS NULL AND NOT EXISTS(SELECT 1 FROM report r WHERE r.work_order_id=w.id AND r.reported_by=s.requested_by AND r.reporter_occupancy_version IS NOT NULL))
                    OR (e.requester_occupancy_version IS NOT NULL AND w.booking_owner_role='USER' AND EXISTS(
                     SELECT 1 FROM report r WHERE r.work_order_id=w.id AND r.reported_by=s.requested_by
                     AND r.organization_id=w.organization_id AND r.complex_id=w.complex_id AND r.location_id=w.location_id
                     AND r.reporter_occupancy_version=e.requester_occupancy_version AND r.reporter_home_location_id=e.requester_home_location_id
                     AND w.location_id=e.requester_home_location_id)))
                """,Long.class,item.eventId(),item.resourceId(),r.organizationId(),r.complexId(),r.memberId());
            if(ids.size()!=1)continue;
            var schedule=schedules.findById(item.resourceId()).orElse(null);
            var order=orders.findById(ids.getFirst()).orElse(null);
            if(schedule==null||order==null||!Objects.equals(schedule.getWorkOrderId(),ids.getFirst())
                ||!Objects.equals(schedule.getRequestedBy(),r.memberId())||!Objects.equals(order.getOrganizationId(),r.organizationId())
                ||!Objects.equals(order.getComplexId(),r.complexId()))continue;
            try {
                if(Objects.equals(policy.requireViewSchedule(bearer,order,schedule),r.memberId())){
                    verified.add(item);
                    String name=order.getTitle();
                    if(name!=null&&!name.isBlank()&&name.length()<=500)names.put(Long.toString(item.resourceId()),name);
                }
            } catch(BusinessException ex) {
                if(ex.getErrorCode()!=ErrorCode.ORG_ACCESS_DENIED&&ex.getErrorCode()!=ErrorCode.RESOURCE_NOT_FOUND)throw ex;
            }
        }
        return new Result(r.memberId(),r.organizationId(),r.complexId(),List.copyOf(verified),Map.copyOf(names));
    }
    private static boolean positive(Long id){return id!=null&&id>0;}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");}
}
