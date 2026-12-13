package com.fixops.workorder.workorder.dto;

import com.fixops.workorder.workorder.domain.WorkOrderAssignmentHistory;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkOrderAssignmentHistoryResponseDTO {

    private Long id;
    private Long workOrderId;

    private Long fromTechnicianId;
    private Long toTechnicianId;

    private Long changedBy;
    private String fromTechnicianName;
    private String toTechnicianName;
    private String changedByName;
    private Instant createdAt;

    public WorkOrderAssignmentHistoryResponseDTO(Long id, Long workOrderId, Long fromTechnicianId,
            Long toTechnicianId, Long changedBy, Instant createdAt) {
        this(id, workOrderId, fromTechnicianId, toTechnicianId, changedBy, null, null, null, createdAt);
    }

    public static WorkOrderAssignmentHistoryResponseDTO
    fromEntity(WorkOrderAssignmentHistory history) {

        return fromEntity(history, null, null, null);
    }

    public static WorkOrderAssignmentHistoryResponseDTO fromEntity(WorkOrderAssignmentHistory history,
            String fromTechnicianName, String toTechnicianName, String changedByName) {
        return WorkOrderAssignmentHistoryResponseDTO
                .builder()
                .id(history.getId())
                .workOrderId(history.getWorkOrderId())
                .fromTechnicianId(
                        history.getFromTechnicianId()
                )
                .toTechnicianId(
                        history.getToTechnicianId()
                )
                .changedBy(history.getChangedBy())
                .fromTechnicianName(fromTechnicianName)
                .toTechnicianName(toTechnicianName)
                .changedByName(changedByName)
                .createdAt(history.getCreatedAt())
                .build();
    }
}