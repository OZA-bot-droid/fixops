package com.fixops.workorder.workorder.dto;

import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderPriority;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;

// 작업지시 응답 dto
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkOrderResponseDTO {

    private Long id;
    private Long organizationId;
    private Long complexId;
    private Long locationId;
    private Long assetId;
    private Long relatedWorkOrderId;

    // 연관 작업지시 제목
    private String relatedWorkOrderTitle;

    private String title;
    private String description;
    private Long reportedBy;
    private Long assignedTo;
    private WorkOrderPriority priority;

    // 예상 방문 소요시간
    private Integer estimatedDurationMinutes;
    
    private BookingOwnerRole bookingOwnerRole;

    private WorkOrderStatus status;

    private Long version;


    private Instant createdAt;
    private Instant updatedAt;

    // 기존 호출 방식 유지
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder) {

        return fromEntity(workOrder, null);
    }


    // 연관 작업지시 제목을 포함한 DTO 생성
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder, String relatedWorkOrderTitle) {

        return WorkOrderResponseDTO.builder()
                .id(workOrder.getId())
                .organizationId(workOrder.getOrganizationId())
                .complexId(workOrder.getComplexId())
                .locationId(workOrder.getLocationId())
                .assetId(workOrder.getAssetId())
                .relatedWorkOrderId(workOrder.getRelatedWorkOrderId())
                .relatedWorkOrderTitle(relatedWorkOrderTitle)
                .title(workOrder.getTitle())
                .description(workOrder.getDescription())
                .reportedBy(workOrder.getReportedBy())
                .assignedTo(workOrder.getAssignedTo())
                .priority(workOrder.getPriority())
                .estimatedDurationMinutes(workOrder.getEstimatedDurationMinutes())
                .bookingOwnerRole(workOrder.getBookingOwnerRole())
                .status(workOrder.getStatus())
                .version(workOrder.getVersion())
                .createdAt(workOrder.getCreatedAt())
                .updatedAt(workOrder.getUpdatedAt())
                .build();
    }
}