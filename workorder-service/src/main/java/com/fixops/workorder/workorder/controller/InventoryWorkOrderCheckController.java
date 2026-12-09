package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/work-orders")
public class InventoryWorkOrderCheckController {
    private final WorkOrderRepository orders;
    private final MemberAuthorizationClient member;
    private final String key;

    public InventoryWorkOrderCheckController(WorkOrderRepository orders, MemberAuthorizationClient member,
            @Value("${INVENTORY_WORKORDER_SERVICE_KEY:}") String key) {
        this.orders = orders;
        this.member = member;
        this.key = key;
    }

    public record Scope(Long organizationId, Long complexId) {}
    public record Result(Long id, Long organizationId, Long complexId, String status, Long assignedTo) {}

    @PostMapping("/{id}/inventory-check")
    public ResponseEntity<?> check(@PathVariable("id") Long id,
            @RequestHeader(value="Authorization",required=false) String bearer,
            @RequestHeader(value="X-FixOps-Service",required=false) String service,
            @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
            @RequestBody Scope scope) {
        if (key == null || key.length() < 43) throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        if (!"inventory".equals(service) || credential == null
                || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), credential.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        if (scope == null || scope.organizationId() == null || scope.organizationId() <= 0
                || id == null || id <= 0 || (scope.complexId()!=null && scope.complexId()<=0))
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        var decision = member.checkInventoryUsage(bearer, scope.organizationId(), scope.complexId());
        var order = orders.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        if (!Objects.equals(order.getOrganizationId(), scope.organizationId())
                || !Objects.equals(order.getComplexId(), scope.complexId()))
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        if (decision.role() != MemberRole.ADMIN && (decision.role()!=MemberRole.TECHNICIAN
                || !Objects.equals(order.getAssignedTo(), decision.memberId())))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(
                new Result(order.getId(), order.getOrganizationId(), order.getComplexId(),
                    order.getStatus().name(), order.getAssignedTo())));
    }
}
