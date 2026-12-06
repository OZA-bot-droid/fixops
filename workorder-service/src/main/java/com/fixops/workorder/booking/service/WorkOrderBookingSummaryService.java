package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.dto.WorkOrderBookingSummary;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, propagation = Propagation.MANDATORY)
public class WorkOrderBookingSummaryService {

    private final MaintenanceScheduleRepository scheduleRepository;

    // 작업지시별 예약 요약 일괄 조회
    public Map<Long, WorkOrderBookingSummary> getSummaries(List<WorkOrder> orders) {

        if (orders.isEmpty()) {

            return Map.of();
        }

        List<Long> ids = orders.stream().map(WorkOrder::getId).toList();

        Map<Long, MaintenanceSchedule> selected = new HashMap<>();

        // 1. 작업지시별 최신 예약 조회
        scheduleRepository.findStaffLatestSchedules(ids).forEach(
                schedule -> selected.put(schedule.getWorkOrderId(), schedule));

        // 2. 활성 예약이 존재하면 최신 이력보다 우선 적용
        scheduleRepository.findStaffActiveSchedules(ids, MaintenanceScheduleStatus.activeStatuses()).forEach(
                schedule -> selected.put(schedule.getWorkOrderId(), schedule));

        // 3. 작업지시별 예약 요약 생성
        Map<Long, WorkOrderBookingSummary> result = new HashMap<>();

        orders.forEach(order -> result.put(order.getId(),
                WorkOrderBookingSummary.resolve(order, selected.get(order.getId()))));

        return result;
    }
}