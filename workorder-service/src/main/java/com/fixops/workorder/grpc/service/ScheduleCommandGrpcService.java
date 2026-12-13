package com.fixops.workorder.grpc.service;

import com.fixops.workorder.booking.dto.ScheduleSaveDTO;
import com.fixops.workorder.booking.dto.ScheduleReadDTO;

import com.fixops.workorder.booking.service.MaintenanceScheduleService;
import com.fixops.workorder.booking.service.ScheduleQueryService;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.grpc.exception.GrpcExceptionMapper;
import com.fixops.workorder.grpc.security.GrpcAuthContext;

import com.fixops.workorder.grpc.v1.CreateScheduleRequest;
import com.fixops.workorder.grpc.v1.ScheduleCommandResponse;
import com.fixops.workorder.grpc.v1.ScheduleCommandServiceGrpc;
import com.fixops.workorder.booking.dto.ScheduleCancelDTO;

import com.fixops.workorder.grpc.v1.CancelScheduleRequest;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;

@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduleCommandGrpcService extends ScheduleCommandServiceGrpc.ScheduleCommandServiceImplBase {

    private final MaintenanceScheduleService maintenanceScheduleService;

    private final ScheduleQueryService scheduleQueryService;

    private final ScheduleGrpcService scheduleGrpcService;

    private final JsonMapper jsonMapper;


    // gRPC 방문 예약 등록
    @Override
    public void createSchedule(CreateScheduleRequest request,
                               StreamObserver<ScheduleCommandResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 요청값 검증
            validateCreateRequest(request);

            // 3. 기존 예약 등록 DTO 변환
            ScheduleSaveDTO dto = toScheduleSaveDTO(request);

            // 4. 사용자 확인 증표 및 인증 범위 기반 예약 등록
            var result = maintenanceScheduleService.createScheduleForScope(dto, auth.bearer(),
                    request.getIdempotencyKey(), auth.organizationId(), auth.complexId(),
                    request.getConfirmationToken());

            // 5. 저장된 예약 등록 응답 검증
            if (result == null || result.status() != 201 || result.body() == null || result.body().isBlank()) {

                throw new IllegalStateException("Invalid create schedule response");
            }

            // 6. 기존 서비스 응답에서 예약 ID 추출
            long scheduleId = extractCreatedScheduleId(result.body(), request.getWorkOrderId());

            // 7. 최신 방문 예약 정보 조회
            ScheduleReadDTO schedule = scheduleQueryService.getScheduleForScope(scheduleId, auth.bearer(),
                    auth.organizationId(), auth.complexId());

            // 8. 예약 응답 정합성 검증
            validateCreatedSchedule(schedule, scheduleId, request.getWorkOrderId(), auth);

            // 9. Protobuf 응답 생성
            ScheduleCommandResponse response = ScheduleCommandResponse.newBuilder().setSchedule(
                    scheduleGrpcService.toScheduleItem(schedule)).setProcessedAt(Instant.now().toString()).build();

            // 10. 응답 전송
            responseObserver.onNext(response);

            // 11. RPC 정상 종료
            responseObserver.onCompleted();
        } catch (DateTimeParseException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(new BusinessException(ErrorCode.INVALID_INPUT)));
        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));
        } catch (Exception ex) {

            log.error("Unexpected create schedule RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }

    // =====================================
    // gRPC 방문 예약 취소
    // =====================================
    @Override
    public void cancelSchedule(CancelScheduleRequest request,
                               StreamObserver<ScheduleCommandResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 예약 취소 요청값 검증
            validateCancelRequest(request);

            // 3. 기존 예약 취소 DTO 변환
            ScheduleCancelDTO dto = new ScheduleCancelDTO();

            dto.setReason(request.getReason());

            // 4. 인증 범위 및 사용자 확인 기반 예약 취소
            var result = maintenanceScheduleService.cancelScheduleForScope(request.getScheduleId(), dto, auth.bearer(),
                    request.getIdempotencyKey(), auth.organizationId(), auth.complexId(),
                    request.getConfirmationToken());

            // 5. 기존 예약 취소 응답 검증
            if (result == null || result.status() != 200 || result.body() == null || result.body().isBlank()) {

                throw new IllegalStateException("Invalid cancel schedule response");
            }

            // 6. 기존 취소 응답의 예약 및 작업지시 ID 확인
            long workOrderId = extractCancelledScheduleWorkOrderId(result.body(), request.getScheduleId());

            // 7. 최신 예약 상세 조회
            ScheduleReadDTO schedule = scheduleQueryService.getScheduleForScope(request.getScheduleId(), auth.bearer(),
                    auth.organizationId(), auth.complexId());

            // 8. 최신 조회 응답 정합성 검증
            validateCancelledSchedule(schedule, request.getScheduleId(), workOrderId, auth);

            // 9. Protobuf 응답 생성
            ScheduleCommandResponse response = ScheduleCommandResponse.newBuilder().setSchedule(
                    scheduleGrpcService.toScheduleItem(schedule)).setProcessedAt(Instant.now().toString()).build();

            // 10. 응답 전송
            responseObserver.onNext(response);

            // 11. RPC 정상 종료
            responseObserver.onCompleted();
        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));
        } catch (Exception ex) {

            log.error("Unexpected cancel schedule RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }

    // 방문 예약 등록 요청값 검증
    private void validateCreateRequest(CreateScheduleRequest request) {

        // 1. 필수 요청값 검증
        if (request.getWorkOrderId() <= 0 || request.getStartAt().isBlank() || request.getEndAt().isBlank()) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 방문 예약 요청사항 길이 검증
        if (request.hasReason() && request.getReason().length() > 1000) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. 멱등성 키 검증
        if (request.getIdempotencyKey().isBlank() || request.getIdempotencyKey().length() > 200) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 4. 사용자 최종 확인 증표 필수 검증
        if (request.getConfirmationToken().isBlank()) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 5. 과도한 증표 길이 제한
        if (request.getConfirmationToken().length() > 4096) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // Protobuf 요청을 기존 등록 DTO로 변환
    private ScheduleSaveDTO toScheduleSaveDTO(CreateScheduleRequest request) {

        // 1. 방문 시각 변환
        Instant startAt = Instant.parse(request.getStartAt());

        Instant endAt = Instant.parse(request.getEndAt());

        // 2. 방문 시각 유효성 검증
        if (!endAt.isAfter(startAt)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. 기존 예약 등록 DTO 생성
        ScheduleSaveDTO dto = new ScheduleSaveDTO();

        dto.setWorkOrderId(request.getWorkOrderId());

        dto.setStartAt(startAt);

        dto.setEndAt(endAt);

        dto.setReason(request.hasReason() ? request.getReason() : null);

        return dto;
    }

    // 기존 예약 등록 응답에서 예약 ID 추출
    private long extractCreatedScheduleId(String responseBody, long expectedWorkOrderId) {

        // 1. 기존 ApiResponse JSON 파싱
        var root = jsonMapper.readTree(responseBody);

        // 2. 성공 응답 확인
        if (!root.path("success").isBoolean() || !root.path("success").asBoolean()) {

            throw new IllegalStateException("Schedule creation was not successful");
        }

        // 3. 예약 데이터 확인
        var data = root.path("data");

        if (!data.isObject()) {

            throw new IllegalStateException("Missing created schedule data");
        }

        // 4. 응답 ID 타입 검증
        var scheduleIdNode = data.path("id");

        var workOrderIdNode = data.path("workOrderId");

        if (!scheduleIdNode.isIntegralNumber() || !workOrderIdNode.isIntegralNumber() || !scheduleIdNode.canConvertToLong() || !workOrderIdNode.canConvertToLong()) {

            throw new IllegalStateException("Invalid created schedule IDs");
        }

        long scheduleId = scheduleIdNode.asLong();

        long workOrderId = workOrderIdNode.asLong();

        // 5. 예약 ID 검증
        if (scheduleId <= 0) {

            throw new IllegalStateException("Invalid created schedule ID");
        }

        // 6. 작업지시 ID 일치 여부 검증
        if (workOrderId != expectedWorkOrderId) {

            throw new IllegalStateException("Created schedule work order mismatch");
        }

        return scheduleId;
    }

    // 등록된 방문 예약 응답 정합성 검증
    private void validateCreatedSchedule(ScheduleReadDTO schedule, long scheduleId, long workOrderId,
                                         GrpcAuthContext auth) {

        // 1. 예약 응답 존재 여부
        if (schedule == null) {

            throw new IllegalStateException("Missing created schedule");
        }

        // 2. 예약 및 작업지시 ID 검증
        if (!Objects.equals(scheduleId, schedule.id()) || !Objects.equals(workOrderId, schedule.workOrderId())) {

            throw new IllegalStateException("Created schedule response mismatch");
        }

        // 3. 조직 및 단지 범위 검증
        if (!Objects.equals(auth.organizationId(), schedule.organizationId()) || !Objects.equals(auth.complexId(),
                schedule.complexId())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }
    }

    // =====================================
    // 방문 예약 취소 요청값 검증
    // =====================================
    private void validateCancelRequest(CancelScheduleRequest request) {

        // 1. 방문 예약 ID 검증
        if (request.getScheduleId() <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 취소 사유 검증
        if (request.getReason().isBlank() || request.getReason().length() > 1000) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 3. 멱등성 키 검증
        if (request.getIdempotencyKey().isBlank() || request.getIdempotencyKey().length() > 200) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 4. 사용자 최종 확인 증표 필수
        if (request.getConfirmationToken().isBlank()) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 5. 증표 길이 제한
        if (request.getConfirmationToken().length() > 4096) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // =====================================
    // 기존 예약 취소 응답에서 작업지시 ID 추출
    // =====================================
    private long extractCancelledScheduleWorkOrderId(String responseBody, long expectedScheduleId) {

        // 1. 기존 ApiResponse JSON 파싱
        var root = jsonMapper.readTree(responseBody);

        // 2. 성공 응답 검증
        if (!root.path("success").isBoolean() || !root.path("success").asBoolean()) {

            throw new IllegalStateException("Schedule cancellation was not successful");
        }

        // 3. 예약 응답 데이터 확인
        var data = root.path("data");

        if (!data.isObject()) {

            throw new IllegalStateException("Missing cancelled schedule data");
        }

        // 4. 예약 및 작업지시 ID 노드 조회
        var scheduleIdNode = data.path("id");

        var workOrderIdNode = data.path("workOrderId");

        // 5. ID 타입 및 범위 검증
        if (!scheduleIdNode.isIntegralNumber() || !scheduleIdNode.canConvertToLong() || !workOrderIdNode.isIntegralNumber() || !workOrderIdNode.canConvertToLong()) {

            throw new IllegalStateException("Invalid cancelled schedule IDs");
        }

        long scheduleId = scheduleIdNode.asLong();

        long workOrderId = workOrderIdNode.asLong();

        // 6. 요청한 예약 ID 일치 여부 확인
        if (scheduleId <= 0 || scheduleId != expectedScheduleId || workOrderId <= 0) {

            throw new IllegalStateException("Cancelled schedule response ID mismatch");
        }

        // 7. 실제 취소 처리 결과 확인
        var statusNode = data.path("status");

        if (!statusNode.isTextual() || !"CANCELLED".equals(statusNode.asText())) {

            throw new IllegalStateException("Invalid cancelled schedule status");
        }

        // 8. 작업지시 ID 반환
        return workOrderId;
    }

    // =====================================
    // 취소된 방문 예약 응답 정합성 검증
    // =====================================
    private void validateCancelledSchedule(ScheduleReadDTO schedule, long scheduleId, long workOrderId,
                                           GrpcAuthContext auth) {

        // 1. 예약 정보 존재 여부 확인
        if (schedule == null) {

            throw new IllegalStateException("Missing cancelled schedule");
        }

        // 2. 예약 및 작업지시 ID 검증
        if (!Objects.equals(scheduleId, schedule.id()) || !Objects.equals(workOrderId, schedule.workOrderId())) {

            throw new IllegalStateException("Cancelled schedule response mismatch");
        }

        // 3. 조직 및 단지 범위 재검증
        if (!Objects.equals(auth.organizationId(), schedule.organizationId()) || !Objects.equals(auth.complexId(),
                schedule.complexId())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 4. 예약 취소 상태 검증
        if (schedule.status() != MaintenanceScheduleStatus.CANCELLED) {

            throw new IllegalStateException("Schedule was not cancelled");
        }

        // 5. 예약 취소 시각 확인
        if (schedule.cancelledAt() == null) {

            throw new IllegalStateException("Missing schedule cancellation time");
        }

        // 6. 예약 취소 가능 여부 정합성 확인
        if (schedule.canCancel()) {

            throw new IllegalStateException("Cancelled schedule cannot be cancelled again");
        }
    }
}