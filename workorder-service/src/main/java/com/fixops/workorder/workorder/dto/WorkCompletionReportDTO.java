package com.fixops.workorder.workorder.dto;

import com.fixops.workorder.workorder.domain.WorkOrderCompletionReport;

import java.time.Instant;

/** 권한이 확인된 작업지시 상세에서만 조회하는 내부 작업 보고서. */
public record WorkCompletionReportDTO(String failureCause, String workContent, Instant completedAt) {

    public static WorkCompletionReportDTO fromEntity(WorkOrderCompletionReport report) {
        if (report == null) {
            return null;
        }
        return new WorkCompletionReportDTO(report.getFailureCause(), report.getWorkContent(),
                report.getCompletedAt());
    }
}
