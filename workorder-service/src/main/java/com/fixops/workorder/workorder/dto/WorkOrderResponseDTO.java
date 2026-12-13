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
import com.fixops.workorder.booking.dto.WorkOrderBookingSummary;

// 작업지시 응답 dto
@Getter
@Builder(toBuilder = true)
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

    // 작업지시 등록자 ID
    private Long reportedBy;

    // 작업지시 등록자 이름
    private String reportedByName;

    // 담당 기술자 ID
    private Long assignedTo;

    // 담당 기술자 이름
    private String assignedToName;

    private WorkOrderPriority priority;

    // 예상 방문 소요시간
    private Integer estimatedDurationMinutes;

    private BookingOwnerRole bookingOwnerRole;

    // 방문 예약 요약
    private WorkOrderBookingSummary bookingSummary;

    // 작업 시작 가능 여부
    private Boolean canStartWork;

    // 작업 시작 불가 사유
    private String workStartUnavailableReason;

    private WorkOrderStatus status;

    // 작업지시 상세 또는 완료 응답에서만 제공
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private WorkCompletionReportDTO completionReport;

    public WorkOrderResponseDTO withCompletionReport(WorkCompletionReportDTO report) {
        return toBuilder().completionReport(report).build();
    }

    private Long version;


    private Instant createdAt;
    private Instant updatedAt;

    // 기존 호출 방식
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder) {

        return fromEntity(workOrder, null);
    }

    // 연관 작업지시 제목을 포함한 DTO 생성
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder, String relatedWorkOrderTitle) {

        return fromEntity(workOrder, relatedWorkOrderTitle, null, null);
    }

    // 작업 시작 가능 여부까지 포함한 DTO 생성
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder, String relatedWorkOrderTitle,
                                                  Boolean canStartWork, String workStartUnavailableReason) {

        return fromEntity(workOrder, relatedWorkOrderTitle, canStartWork, workStartUnavailableReason, null);
    }

    // 기존 방문 예약 요약을 포함한 DTO 생성 방식 유지
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder, String relatedWorkOrderTitle,
                                                  Boolean canStartWork, String workStartUnavailableReason,
                                                  WorkOrderBookingSummary bookingSummary) {

        return fromEntity(workOrder, relatedWorkOrderTitle, canStartWork, workStartUnavailableReason, bookingSummary,
                          null, null);
    }


    // 회원 이름까지 포함한 DTO 생성
    public static WorkOrderResponseDTO fromEntity(WorkOrder workOrder, String relatedWorkOrderTitle,
                                                  Boolean canStartWork, String workStartUnavailableReason,
                                                  WorkOrderBookingSummary bookingSummary, String reportedByName,
                                                  String assignedToName) {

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
                .reportedByName(reportedByName)
                .assignedTo(workOrder.getAssignedTo())
                .assignedToName(assignedToName)
                .priority(workOrder.getPriority())
                .estimatedDurationMinutes(workOrder.getEstimatedDurationMinutes())
                .bookingOwnerRole(workOrder.getBookingOwnerRole())
                .bookingSummary(bookingSummary)
                .status(workOrder.getStatus())
                .canStartWork(canStartWork)
                .workStartUnavailableReason(workStartUnavailableReason)
                .version(workOrder.getVersion())
                .createdAt(workOrder.getCreatedAt())
                .updatedAt(workOrder.getUpdatedAt())
                .build();
    }
}