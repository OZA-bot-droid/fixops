package com.fixops.workorder.workorder.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "work_order_completion_report")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkOrderCompletionReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "work_order_id", nullable = false, unique = true, updatable = false)
    private Long workOrderId;

    @Column(name = "failure_cause", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String failureCause;

    @Column(name = "work_content", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String workContent;

    @Column(name = "reported_by", nullable = false, updatable = false)
    private Long reportedBy;

    @Column(name = "completed_at", nullable = false, updatable = false)
    private Instant completedAt;

    public WorkOrderCompletionReport(Long workOrderId, String failureCause, String workContent,
                                     Long reportedBy, Instant completedAt) {
        if (workOrderId == null || workOrderId <= 0
                || failureCause == null || failureCause.isBlank() || failureCause.length() > 2000
                || workContent == null || workContent.isBlank() || workContent.length() > 2000
                || reportedBy == null || reportedBy <= 0 || completedAt == null) {
            throw new IllegalArgumentException("Invalid completion report");
        }

        this.workOrderId = workOrderId;
        this.failureCause = failureCause.strip();
        this.workContent = workContent.strip();
        this.reportedBy = reportedBy;
        this.completedAt = completedAt;
    }
}
