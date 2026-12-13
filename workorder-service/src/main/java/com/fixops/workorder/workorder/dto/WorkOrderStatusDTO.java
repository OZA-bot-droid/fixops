package com.fixops.workorder.workorder.dto;

import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 작업 상태 변경 dto
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class WorkOrderStatusDTO {

    // 변경할 작업 상태
    @NotNull(message = "작업 상태는 필수입니다.")
    private WorkOrderStatus status;

    @NotNull(message = "버전은 필수입니다.")
    @PositiveOrZero
    private Long expectedVersion;

    // 작업 완료 요청에서만 사용한다.
    @Size(max = 2000, message = "고장 원인은 최대 2000자입니다.")
    private String failureCause;

    @Size(max = 2000, message = "작업 내용은 최대 2000자입니다.")
    private String workContent;

    // 기존 상태 변경 호출 방식 유지
    public WorkOrderStatusDTO(WorkOrderStatus status, Long expectedVersion) {
        this(status, expectedVersion, null, null);
    }
}
