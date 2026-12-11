package com.fixops.workorder.workorder.dto;

import com.fixops.workorder.workorder.domain.WorkOrderHistory;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

// 상태 변경 이력 응답 dto
@Getter
@Builder
@AllArgsConstructor
public class WorkOrderHistoryResponseDTO {
    private Long id;
    private Long workOrderId;
    private WorkOrderStatus fromStatus;
    private WorkOrderStatus toStatus;
    private Long changedBy;

    // 상태 변경자 이름
    private String changedByName;

    private Instant createdAt;

    // 기존 DTO 생성 방식 유지
    public static WorkOrderHistoryResponseDTO fromEntity(WorkOrderHistory history) {

        return fromEntity(history, null);
    }

    // 변경자 이름을 포함한 DTO 생성
    public static WorkOrderHistoryResponseDTO fromEntity(WorkOrderHistory history, String changedByName) {

        return WorkOrderHistoryResponseDTO.builder()
                .id(history.getId())
                .workOrderId(history.getWorkOrderId())
                .fromStatus(history.getFromStatus())
                .toStatus(history.getToStatus())
                .changedBy(history.getChangedBy())
                .changedByName(changedByName)
                .createdAt(history.getCreatedAt())
                .build();
    }

}
