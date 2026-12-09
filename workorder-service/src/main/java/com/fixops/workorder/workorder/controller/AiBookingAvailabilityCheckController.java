package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Read-only authorization, not a reservation or a guarantee of availability. */
@RestController
@RequestMapping("/internal/work-orders")
public class AiBookingAvailabilityCheckController {
    private final WorkOrderRepository orders;
    private final BookingAccessPolicy policy;
    private final String key;
    public AiBookingAvailabilityCheckController(WorkOrderRepository orders, BookingAccessPolicy policy,
        @Value("${AI_WORKORDER_READ_KEY:}") String key) {
        this.orders=orders; this.policy=policy; this.key=key;
    }
    public record Scope(Long organizationId, Long complexId, List<Long> workOrderIds) {}
    public record Result(boolean allowed, Long memberId, Long organizationId, Long complexId,
        String role, String accountType, String operation, List<Long> workOrderIds) {}

    @PostMapping("/booking-availability-check")
    public ResponseEntity<?> check(
        @RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @RequestBody Scope scope) {
        if(key==null||key.startsWith("REPLACE_")||!key.matches("[A-Za-z0-9_+/=-]{43,}"))
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        if(!"ai".equals(service)||credential==null||!MessageDigest.isEqual(
            key.getBytes(StandardCharsets.UTF_8),credential.getBytes(StandardCharsets.UTF_8))) throw denied();
        if(bearer==null||!bearer.matches("Bearer [A-Za-z0-9._~+/=-]+"))
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        if(scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.workOrderIds()==null
            ||scope.workOrderIds().isEmpty()||scope.workOrderIds().size()>100
            ||scope.workOrderIds().stream().anyMatch(id->id==null||id<=0)
            ||new HashSet<>(scope.workOrderIds()).size()!=scope.workOrderIds().size())
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        var ids=List.copyOf(scope.workOrderIds());
        var rows=orders.findByOrganizationIdAndComplexIdAndIdIn(scope.organizationId(),scope.complexId(),ids);
        if(rows==null||rows.size()!=ids.size())throw denied();
        Map<Long,WorkOrder> found=new HashMap<>();
        for(var row:rows) {
            if(row==null||!ids.contains(row.getId())||found.putIfAbsent(row.getId(),row)!=null
                ||!Objects.equals(row.getOrganizationId(),scope.organizationId())
                ||!Objects.equals(row.getComplexId(),scope.complexId()))throw denied();
        }
        AuthorizationDecision first=null;
        for(Long id:ids){
            var d=policy.requireCreateScheduleDecision(bearer,found.get(id));
            if(d==null||!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0
                ||d.membershipId()==null||d.membershipId()<=0||!"PERSONAL".equals(d.accountType())||!d.validOccupancy()
                ||!Objects.equals(d.organizationId(),scope.organizationId())||!Objects.equals(d.complexId(),scope.complexId())
                ||(d.role()!=MemberRole.ADMIN&&d.role()!=MemberRole.TECHNICIAN))throw denied();
            if(first!=null&&(!Objects.equals(first.memberId(),d.memberId())
                ||!Objects.equals(first.membershipId(),d.membershipId())||first.role()!=d.role()))throw denied();
            first=d;
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
            new Result(true,first.memberId(),scope.organizationId(),scope.complexId(),first.role().name(),
                "PERSONAL","BOOKING_WRITE",ids)));
    }
    private static BusinessException denied(){return new BusinessException(ErrorCode.ORG_ACCESS_DENIED);}
}
