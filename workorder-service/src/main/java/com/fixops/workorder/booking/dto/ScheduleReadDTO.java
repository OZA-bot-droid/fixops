package com.fixops.workorder.booking.dto;

import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import java.time.Instant;

// 조회 전용
public record ScheduleReadDTO(

        Long id,

        Long workOrderId,

        String workOrderTitle,

        Long organizationId,

        Long complexId,

        Long locationId,

        Long assetId,

        WorkOrderStatus workOrderStatus,

        Long technicianId,

        // 담당 기술자 이름
        String technicianName,

        Long requestedBy,

        // 예약 요청자 이름
        String requestedByName,

        // 방문 예약 요청 사항
        String requestReason,

        Instant startAt,

        Instant endAt,

        MaintenanceScheduleStatus status,

        Long currentProposalId,

        ScheduleProposalResponseDTO currentProposal,

        Long expectedResponderId,

        Instant negotiationExpiresAt,

        Instant confirmedAt,

        Long cancelledBy,

        Instant cancelledAt,

        String cancellationReason,

        Long completedBy,

        Instant completedAt,

        Instant createdAt,

        Instant updatedAt,

        // 조회한 사용자가 현재 제안에 응답 가능한지
        boolean canRespond,

        // 조회한 사용자가 예약 취소 가능한지
        boolean canCancel,

        // 조회한 사용자가 방문 완료 가능한지
        boolean canComplete,

        // 실제 응답 기한이 이미 경과했는지
        boolean responseExpired,

        // 예정 종료 시각을 경과했으나 방문 완료되지 않은 상태
        boolean overdue,

        // 이전 미완료 예약으로 인한 방문 지연 가능성
        boolean delayRisk
) {
}