package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Internal all-or-nothing current resource decision. Never returns work content. */
@RestController
@RequestMapping("/internal/work-orders")
public class AiWorkOrderReadCheckController {
    private final WorkOrderRepository orders;
    private final MemberAuthorizationClient member;
    private final String key;
    public AiWorkOrderReadCheckController(WorkOrderRepository orders, MemberAuthorizationClient member,
        @Value("${AI_WORKORDER_READ_KEY:}") String key) {
        this.orders=orders;
        this.member=member;
        this.key=key;
    }
    public record Scope(Long organizationId, Long complexId, List<Long> workOrderIds) {}
    public record Result(boolean allowed, Long memberId, Long organizationId, Long complexId,
                         String role, List<Long> workOrderIds) {}

    @PostMapping("/read-check")
    public ResponseEntity<?> check(
        @RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @RequestBody Scope scope) {
        if(key==null || key.length()<43) throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        if(!"ai".equals(service)||credential==null||
            !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),credential.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        if(scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.workOrderIds()==null
            ||scope.workOrderIds().isEmpty()||scope.workOrderIds().size()>100
            ||scope.workOrderIds().stream().anyMatch(id->id==null||id<=0)
            ||new HashSet<>(scope.workOrderIds()).size()!=scope.workOrderIds().size())
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        var decision=member.checkWorkOrderOperation(bearer,scope.organizationId(),scope.complexId(),"WORKORDER_READ");
        if(decision==null||!Boolean.TRUE.equals(decision.allowed())||decision.memberId()==null||decision.memberId()<=0
            ||decision.membershipId()==null||decision.membershipId()<=0||!"PERSONAL".equals(decision.accountType())
            ||!decision.validOccupancy()||!Objects.equals(decision.organizationId(),scope.organizationId())
            ||!Objects.equals(decision.complexId(),scope.complexId())
            ||(decision.role()!=MemberRole.ADMIN&&decision.role()!=MemberRole.TECHNICIAN))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        var ids=List.copyOf(scope.workOrderIds());
        var found=orders.findByOrganizationIdAndComplexIdAndIdIn(scope.organizationId(),scope.complexId(),ids);
        var expected=new HashSet<>(ids);
        if(found==null||found.size()!=ids.size()) throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        for(var order:found){
            if(order==null||!expected.remove(order.getId())
                ||!Objects.equals(order.getOrganizationId(),scope.organizationId())
                ||!Objects.equals(order.getComplexId(),scope.complexId())
                ||(decision.role()==MemberRole.TECHNICIAN&&!Objects.equals(order.getAssignedTo(),decision.memberId())))
                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
        if(!expected.isEmpty())throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
            new Result(true,decision.memberId(),scope.organizationId(),scope.complexId(),decision.role().name(),ids)));
    }
}
