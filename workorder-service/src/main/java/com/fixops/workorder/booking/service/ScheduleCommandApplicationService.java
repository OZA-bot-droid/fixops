package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.dto.ScheduleReadDTO;
import com.fixops.workorder.booking.dto.ScheduleSaveDTO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Objects;


@Service
@RequiredArgsConstructor
public class ScheduleCommandApplicationService {

    private final MaintenanceScheduleService maintenanceScheduleService;

    private final ScheduleQueryService scheduleQueryService;

    private final JsonMapper jsonMapper;


    // gRPC 방문 예약 등록 및 결과 조회
    @Transactional
    public ScheduleReadDTO createSchedule(ScheduleSaveDTO dto, String bearer, String requestKey, Long organizationId,
                                          Long complexId, String confirmationToken) {

        // 1. 기존 예약 등록 서비스 호출
        BookingIdempotencyService.StoredResponse stored = maintenanceScheduleService.createScheduleForScope(dto, bearer,
                                                                                                            requestKey,
                                                                                                            organizationId,
                                                                                                            complexId,
                                                                                                            confirmationToken);


        // 2. 등록 응답 검증
        if (stored == null || stored.status() != 201 || stored.body() == null || stored.body().isBlank()) {

            throw new IllegalStateException("Invalid stored schedule creation response");
        }


        // 3. 기존 JSON 응답 분석
        var response = jsonMapper.readTree(stored.body());

        if (response == null || !response.path("success").asBoolean()) {

            throw new IllegalStateException("Schedule creation response is not successful");
        }


        var data = response.path("data");


        // 4. 예약 ID 및 작업지시 ID 확인
        var scheduleIdNode = data.path("id");

        var workOrderIdNode = data.path("workOrderId");

        if (!scheduleIdNode.isIntegralNumber() || !scheduleIdNode.canConvertToLong() || !workOrderIdNode.isIntegralNumber() || !workOrderIdNode.canConvertToLong()) {

            throw new IllegalStateException("Invalid schedule creation response identifiers");
        }


        long scheduleId = scheduleIdNode.asLong();

        long workOrderId = workOrderIdNode.asLong();


        if (scheduleId <= 0 || !Objects.equals(workOrderId, dto.getWorkOrderId())) {

            throw new IllegalStateException("Schedule creation response ID mismatch");
        }


        // 5. 기존 gRPC 상세 조회 로직 재사용
        ScheduleReadDTO result = scheduleQueryService.getScheduleForScope(scheduleId, bearer, organizationId,
                                                                          complexId);


        // 6. 실제 반환할 예약 정보 검증
        if (result == null || !Objects.equals(scheduleId, result.id()) || !Objects.equals(workOrderId,
                                                                                          result.workOrderId()) || !Objects.equals(
                organizationId, result.organizationId()) || !Objects.equals(complexId, result.complexId())) {

            throw new IllegalStateException("Invalid created schedule details");
        }


        return result;
    }
}