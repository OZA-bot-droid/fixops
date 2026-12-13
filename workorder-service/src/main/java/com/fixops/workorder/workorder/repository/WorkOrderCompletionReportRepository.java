package com.fixops.workorder.workorder.repository;

import com.fixops.workorder.workorder.domain.WorkOrderCompletionReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WorkOrderCompletionReportRepository extends JpaRepository<WorkOrderCompletionReport, Long> {
    Optional<WorkOrderCompletionReport> findByWorkOrderId(Long workOrderId);
}
