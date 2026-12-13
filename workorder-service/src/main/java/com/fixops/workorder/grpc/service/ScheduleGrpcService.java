package com.fixops.workorder.grpc.service;

import com.fixops.workorder.booking.service.AvailabilityService;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.grpc.exception.GrpcExceptionMapper;
import com.fixops.workorder.grpc.security.GrpcAuthContext;

import com.fixops.workorder.grpc.v1.AvailabilityRequest;
import com.fixops.workorder.grpc.v1.AvailabilityResponse;
import com.fixops.workorder.grpc.v1.AvailableSlot;
import com.fixops.workorder.grpc.v1.ScheduleQueryServiceGrpc;
import com.fixops.workorder.booking.dto.ReportBookingContextDTO;
import com.fixops.workorder.booking.service.ScheduleQueryService;

import com.fixops.workorder.grpc.v1.ReportBookingContextRequest;
import com.fixops.workorder.grpc.v1.ReportBookingContextResponse;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import com.fixops.workorder.booking.dto.ScheduleReadDTO;
import com.fixops.workorder.booking.dto.ScheduleSearchDTO;

import com.fixops.workorder.grpc.v1.ScheduleItem;
import com.fixops.workorder.grpc.v1.ScheduleSearchRequest;
import com.fixops.workorder.grpc.v1.SchedulePageResponse;
import com.fixops.workorder.grpc.v1.GetScheduleRequest;
import com.fixops.workorder.grpc.v1.ScheduleResponse;
import com.fixops.workorder.booking.dto.ReportBookingHistoryDTO;

import com.fixops.workorder.grpc.v1.WorkOrderSchedulesRequest;
import com.fixops.workorder.grpc.v1.WorkOrderSchedulesResponse;

import com.fixops.workorder.grpc.v1.ReportBookingHistoryRequest;
import com.fixops.workorder.grpc.v1.ReportBookingHistoryResponse;
import com.fixops.workorder.grpc.v1.ReportBookingHistoryItem;

import com.fixops.workorder.booking.holiday.dto.ClosedDaysResponseDTO;
import com.fixops.workorder.booking.holiday.service.HolidayCalendarService;

import com.fixops.workorder.grpc.v1.ClosedDay;
import com.fixops.workorder.grpc.v1.ClosedDaysRequest;
import com.fixops.workorder.grpc.v1.ClosedDaysResponse;

import java.time.YearMonth;

import java.util.List;
import org.springframework.data.domain.Page;

import java.util.Objects;
import java.util.function.BiFunction;

import java.time.Instant;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;


@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduleGrpcService extends ScheduleQueryServiceGrpc.ScheduleQueryServiceImplBase {

    private final AvailabilityService availabilityService;
    private final ScheduleQueryService scheduleQueryService;

    private final HolidayCalendarService holidayCalendarService;

    // MCP에 전달하는 예약 목록의 최대 페이지 크기
    private static final int MAX_GRPC_PAGE_SIZE = 20;

    private static final int DEFAULT_GRPC_PAGE_SIZE = 10;

    // 작업지시별 예약 이력 조회
    private static final int DEFAULT_GRPC_HISTORY_LIMIT = 20;

    private static final int MAX_GRPC_HISTORY_LIMIT = 100;


    // 신고별 예약 이력 조회
    private static final int DEFAULT_GRPC_REPORT_HISTORY_PAGE_SIZE = 5;

    // gRPC 예약 가능 시간 후보 조회
    @Override
    public void getAvailableSlots(AvailabilityRequest request, StreamObserver<AvailabilityResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }


            // 2. 요청값 검증
            if (request.getWorkOrderId() <= 0 || !request.getDate().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }


            // 3. 날짜 변환
            LocalDate date = LocalDate.parse(request.getDate());


            // 4. 기존 예약 가능 시간 조회 서비스 호출
            var result = availabilityService.getAvailableSlotsForScope(request.getWorkOrderId(), date, auth.bearer(),
                                                                       auth.organizationId(), auth.complexId());


            // 조회 요청과 내부 응답의 정합성 검증
            if (result == null || !Objects.equals(request.getWorkOrderId(), result.workOrderId()) || !Objects.equals(
                    date, result.date()) || result.slots() == null) {

                throw new IllegalStateException("Invalid availability response");
            }

            // 5. 기존 DTO를 Protocol Buffers 응답으로 변환
            var response = AvailabilityResponse.newBuilder().setWorkOrderId(result.workOrderId()).setDate(
                    result.date().toString()).setTimeZone(result.timeZone()).setDurationMinutes(
                    result.durationMinutes()).setSlotIntervalMinutes(result.slotIntervalMinutes()).setCheckedAt(
                    result.checkedAt().toString());


            // 6. 예약 불가능 사유
            if (result.unavailableReason() != null) {

                response.setUnavailableReason(result.unavailableReason());
            }


            // 7. 예약 가능 시간 슬롯 변환
            for (var slot : result.slots()) {

                AvailableSlot availableSlot = AvailableSlot.newBuilder().setSlotId(
                                UUID.randomUUID().toString()) // 기존 slotId의 기술자 ID 비노출
                        .setStartAt(slot.startAt().toString()).setEndAt(slot.endAt().toString()).build();

                response.addSlots(availableSlot);
            }

            // 8. 응답 전송
            responseObserver.onNext(response.build());

            // 9. RPC 정상 종료
            responseObserver.onCompleted();


        } catch (DateTimeParseException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(new BusinessException(ErrorCode.INVALID_INPUT)));


        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));


        } catch (Exception ex) {

            log.error("Unexpected availability RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }



    // gRPC 신고 기반 방문 예약 정보 조회
    @Override
    public void getReportBookingContext(ReportBookingContextRequest request,
                                        StreamObserver<ReportBookingContextResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 신고 ID 검증
            if (request.getReportId() <= 0) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 3. 기존 신고 기반 예약 조회 서비스 호출
            ReportBookingContextDTO result = scheduleQueryService.getReportBookingContextForScope(request.getReportId(),
                                                                                                  auth.bearer(),
                                                                                                  auth.organizationId(),
                                                                                                  auth.complexId());

            // 요청 신고 ID와 내부 응답 신고 ID 일치 여부 검증
            if (result == null || !Objects.equals(request.getReportId(), result.reportId())) {

                throw new IllegalStateException("Invalid report booking context response");
            }

            // 4. 기존 DTO를 Protobuf 응답으로 변환
            ReportBookingContextResponse response = toReportBookingContextResponse(result);

            // 5. 응답 전송
            responseObserver.onNext(response);

            // 6. RPC 정상 종료
            responseObserver.onCompleted();

        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));
        } catch (Exception ex) {

            log.error("Unexpected report booking context RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }


    // gRPC 관리자 방문 예약 목록 조회
    @Override
    public void listSchedules(ScheduleSearchRequest request, StreamObserver<SchedulePageResponse> responseObserver) {

        executeScheduleList(request, responseObserver, scheduleQueryService::getSchedules, true);
    }

    // gRPC 기술자 본인 방문 예약 목록 조회
    @Override
    public void listMySchedules(ScheduleSearchRequest request, StreamObserver<SchedulePageResponse> responseObserver) {

        executeScheduleList(request, responseObserver, scheduleQueryService::getMySchedules, false);
    }


    // gRPC 요청자 본인 방문 예약 목록 조회
    @Override
    public void listRequestedSchedules(ScheduleSearchRequest request,
                                       StreamObserver<SchedulePageResponse> responseObserver) {

        executeScheduleList(request, responseObserver, scheduleQueryService::getRequestedSchedules, false);
    }


    // gRPC 방문 예약 상세 조회
    @Override
    public void getSchedule(GetScheduleRequest request, StreamObserver<ScheduleResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 예약 ID 검증
            long scheduleId = request.getScheduleId();

            if (scheduleId <= 0) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 3. 인증 범위 기반 예약 상세 조회
            ScheduleReadDTO result = scheduleQueryService.getScheduleForScope(scheduleId, auth.bearer(),
                                                                              auth.organizationId(), auth.complexId());

            // 4. 조회 결과 존재 여부 검증
            if (result == null) {

                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
            }

            // 5. 요청 및 응답 예약 ID 일치 여부 검증
            if (!Objects.equals(scheduleId, result.id())) {

                throw new IllegalStateException("Schedule response ID mismatch");
            }

            // 6. 조직 및 단지 범위 재검증
            if (!Objects.equals(auth.organizationId(), result.organizationId()) || !Objects.equals(auth.complexId(),
                                                                                                   result.complexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            // 7. Protobuf 응답 생성
            ScheduleResponse response = ScheduleResponse.newBuilder().setSchedule(toScheduleItem(result)).setCheckedAt(
                    Instant.now().toString()).build();

            // 8. 응답 전송
            responseObserver.onNext(response);

            // 9. RPC 정상 종료
            responseObserver.onCompleted();

        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));

        } catch (Exception ex) {

            log.error("Unexpected schedule detail RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }


    // gRPC 작업지시별 방문 예약 이력 조회
    @Override
    public void getWorkOrderSchedules(WorkOrderSchedulesRequest request,
                                      StreamObserver<WorkOrderSchedulesResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 작업지시 ID 검증
            long workOrderId = request.getWorkOrderId();

            if (workOrderId <= 0) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 3. 최대 조회 건수 설정
            int limit = request.hasLimit() ? request.getLimit() : DEFAULT_GRPC_HISTORY_LIMIT;

            if (limit < 1 || limit > MAX_GRPC_HISTORY_LIMIT) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 4. 인증 범위 기반 예약 이력 조회
            List<ScheduleReadDTO> result = scheduleQueryService.getWorkOrderSchedulesForScope(workOrderId,
                                                                                              auth.bearer(),
                                                                                              auth.organizationId(),
                                                                                              auth.complexId(), limit);

            // 5. 내부 응답 정합성 확인
            if (result == null || result.size() > limit + 1) {

                throw new IllegalStateException("Invalid work order schedule history response");
            }

            // 6. 전체 조회 결과의 인증 범위 재검증
            for (ScheduleReadDTO dto : result) {

                if (dto == null) {

                    throw new IllegalStateException("Invalid schedule history item");
                }

                // 작업지시 ID 일치 여부
                if (!Objects.equals(workOrderId, dto.workOrderId())) {

                    throw new IllegalStateException("Work order response ID mismatch");
                }

                // 조직 및 단지 일치 여부
                if (!Objects.equals(auth.organizationId(), dto.organizationId()) || !Objects.equals(auth.complexId(),
                                                                                                    dto.complexId())) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }

            // 7. 최대 조회 건수 초과 여부
            boolean truncated = result.size() > limit;

            // 8. 실제 반환할 예약 이력
            List<ScheduleReadDTO> schedules = result.stream().limit(limit).toList();

            // 9. Protobuf 응답 생성
            var response = WorkOrderSchedulesResponse.newBuilder().setWorkOrderId(workOrderId).setCount(
                    schedules.size()).setTruncated(truncated).setCheckedAt(Instant.now().toString());

            // 10. 기존 ScheduleItem 변환 메서드 재사용
            for (ScheduleReadDTO dto : schedules) {

                response.addSchedules(toScheduleItem(dto));
            }

            // 11. 응답 전송
            responseObserver.onNext(response.build());

            // 12. RPC 정상 종료
            responseObserver.onCompleted();

        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));

        } catch (Exception ex) {

            log.error("Unexpected work order schedule history RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }

    // DTO 변환 메서드
    // ReportBookingContextDTO → Protobuf
    private ReportBookingContextResponse toReportBookingContextResponse(ReportBookingContextDTO dto) {

        // 1. 기본 필수 응답 필드 설정
        var builder = ReportBookingContextResponse.newBuilder()
                .setReportId(dto.reportId())
                .setReportStatus(dto.reportStatus().name())
                .setHasActiveSchedule(dto.hasActiveSchedule())
                .setCanRequestBooking(dto.canRequestBooking())
                .setBookingState(dto.bookingState().name())
                .setScheduleHistoryCount(dto.scheduleHistoryCount())
                .setCheckedAt(Instant.now().toString());


        // 2. 연결된 작업지시 정보
        if (dto.workOrderId() != null) {

            builder.setWorkOrderId(dto.workOrderId());
        }


        if (dto.workOrderTitle() != null) {

            builder.setWorkOrderTitle(dto.workOrderTitle());
        }


        if (dto.workOrderStatus() != null) {

            builder.setWorkOrderStatus(dto.workOrderStatus().name());
        }


        if (dto.technicianName() != null && !dto.technicianName().isBlank()) {
            builder.setTechnicianName(dto.technicianName());
        }

        // 3. 예상 방문 소요시간
        if (dto.estimatedDurationMinutes() != null) {

            builder.setEstimatedDurationMinutes(dto.estimatedDurationMinutes());
        }


        // 4. 예약 생성 주체
        if (dto.bookingOwnerRole() != null) {

            builder.setBookingOwnerRole(dto.bookingOwnerRole().name());
        }


        // 5. 활성 예약 정보
        if (dto.activeScheduleId() != null) {

            builder.setActiveScheduleId(dto.activeScheduleId());
        }


        // 6. 예약 불가 사유
        if (dto.unavailableReason() != null) {

            builder.setUnavailableReason(dto.unavailableReason());
        }


        // 7. 화면에 표시할 현재 또는 최근 예약
        if (dto.displayScheduleId() != null) {

            builder.setDisplayScheduleId(dto.displayScheduleId());
        }


        if (dto.displayScheduleStatus() != null) {

            builder.setDisplayScheduleStatus(dto.displayScheduleStatus().name());
        }


        if (dto.displayScheduleStartAt() != null) {

            builder.setDisplayScheduleStartAt(dto.displayScheduleStartAt().toString());
        }


        if (dto.displayScheduleEndAt() != null) {

            builder.setDisplayScheduleEndAt(dto.displayScheduleEndAt().toString());
        }


        // 8. 최종 응답 생성
        return builder.build();
    }



    // gRPC 방문 예약 목록 공통 실행
    private void executeScheduleList(
            ScheduleSearchRequest request, StreamObserver<SchedulePageResponse> responseObserver,
            BiFunction<ScheduleSearchDTO, String, Page<ScheduleReadDTO>> query, boolean allowTechnicianFilter) {

        // BiFunction : 입력값 두 개를 받아 결과값 하나를 반환
        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. Protobuf 요청 → 기존 검색 DTO
            ScheduleSearchDTO dto = toScheduleSearchDTO(request, auth, allowTechnicianFilter);

            // 3. 역할별 기존 예약 조회 서비스 실행
            Page<ScheduleReadDTO> result = query.apply(dto, auth.bearer());

            // 페이지 응답 정합성 검증
            if (result == null || result.getNumber() != dto.getPage() || result.getSize() != dto.getSize() || result.getNumberOfElements() > dto.getSize()) {

                throw new IllegalStateException("Invalid schedule page response");
            }

            // 4. 응답 범위 검증
            for (ScheduleReadDTO item : result.getContent()) {
                if (!Objects.equals(item.organizationId(), auth.organizationId())
                        || !Objects.equals(item.complexId(), auth.complexId())) {

                    throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
                }
            }

            // 5. Page → Protobuf 응답 변환
            SchedulePageResponse response = toSchedulePageResponse(result);

            // 6. 응답 전송
            responseObserver.onNext(response);

            // 7. RPC 정상 종료
            responseObserver.onCompleted();

        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));
        } catch (Exception ex) {

            log.error("Unexpected schedule list RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }


    // gRPC 일반 사용자 신고별 예약 이력 조회
    @Override
    public void getReportBookingHistory(ReportBookingHistoryRequest request,
                                        StreamObserver<ReportBookingHistoryResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 신고 ID 검증
            long reportId = request.getReportId();

            if (reportId <= 0) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 3. 페이지 조건 설정
            int page = request.hasPage() ? request.getPage() : 0;

            int size = request.hasSize() ? request.getSize() : DEFAULT_GRPC_REPORT_HISTORY_PAGE_SIZE;

            // 4. 페이지 범위 검증
            if (page < 0 || size < 1 || size > MAX_GRPC_PAGE_SIZE) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 5. 인증 범위 기반 신고 예약 이력 조회
            Page<ReportBookingHistoryDTO> result = scheduleQueryService.getReportBookingHistoryForScope(reportId,
                                                                                                        auth.bearer(),
                                                                                                        auth.organizationId(),
                                                                                                        auth.complexId(),
                                                                                                        page, size);

            // 6. 내부 응답 정합성 검증
            if (result == null || result.getNumber() != page || result.getSize() != size || result.getNumberOfElements() > size) {

                throw new IllegalStateException("Invalid report booking history response");
            }

            // 7. Protobuf 응답 생성
            var response = ReportBookingHistoryResponse.newBuilder().setReportId(reportId).setPage(
                    result.getNumber()).setSize(result.getSize()).setTotalElements(
                    result.getTotalElements()).setTotalPages(result.getTotalPages()).setCheckedAt(
                    Instant.now().toString());

            // 8. 개별 예약 이력 변환
            for (ReportBookingHistoryDTO dto : result.getContent()) {

                response.addSchedules(toReportBookingHistoryItem(dto));
            }

            // 9. 응답 전송
            responseObserver.onNext(response.build());

            // 10. RPC 정상 종료
            responseObserver.onCompleted();

        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));

        } catch (Exception ex) {

            log.error("Unexpected report booking history RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }

    // gRPC 월별 방문 예약 제한 날짜 조회
    @Override
    public void getClosedDays(ClosedDaysRequest request, StreamObserver<ClosedDaysResponse> responseObserver) {

        try {

            // 1. 인증 컨텍스트 조회
            GrpcAuthContext auth = GrpcAuthContext.current();

            if (auth == null) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            // 2. 조회 조건 추출
            int year = request.getYear();

            int month = request.getMonth();

            Long locationId = request.hasLocationId() ? request.getLocationId() : null;

            // 3. 요청값 유효성 검증
            if (year < 1 || year > 9999 || month < 1 || month > 12 || (locationId != null && locationId <= 0)) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            // 4. 기존 예약 제한 날짜 조회 서비스 호출
            ClosedDaysResponseDTO result = holidayCalendarService.getClosedDays(year, month, auth.organizationId(),
                    auth.complexId(), locationId, auth.bearer());

            // 5. 내부 응답 정합성 검증
            if (result == null || result.year() != year || result.month() != month || result.closedDays() == null) {

                throw new IllegalStateException("Invalid closed days response");
            }

            // 6. Protobuf 응답 변환
            ClosedDaysResponse response = toClosedDaysResponse(result);

            // 7. 응답 전송
            responseObserver.onNext(response);

            // 8. RPC 정상 종료
            responseObserver.onCompleted();
        } catch (BusinessException ex) {

            responseObserver.onError(GrpcExceptionMapper.toStatus(ex));
        } catch (Exception ex) {

            log.error("Unexpected closed days RPC error: {}", ex.getClass().getSimpleName());

            responseObserver.onError(Status.INTERNAL.withDescription("INTERNAL_ERROR").asRuntimeException());
        }
    }

    // Protobuf 검색 요청 → 기존 검색 DTO
    // ScheduleSearchRe
    // quest → ScheduleSearchDTO 변환
    private ScheduleSearchDTO toScheduleSearchDTO(ScheduleSearchRequest request, GrpcAuthContext auth,
                                                  boolean allowTechnicianFilter) {

        // 1. 인증 범위 검증
        if (auth.organizationId() == null || auth.organizationId() <= 0 || (auth.complexId() != null && auth.complexId() <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 검색 DTO 생성
        ScheduleSearchDTO dto = new ScheduleSearchDTO();

        // 조직 및 단지는 AI 입력값이 아닌
        // 인증 Metadata에서 가져온다.
        dto.setOrganizationId(auth.organizationId());

        dto.setComplexId(auth.complexId());

        // 3. 작업 위치 검색 조건
        if (request.hasLocationId()) {

            dto.setLocationId(request.getLocationId());
        }

        // 4. 설비 검색 조건
        if (request.hasAssetId()) {

            dto.setAssetId(request.getAssetId());
        }


        // 5. 담당 기술자 검색 조건
        if (request.hasTechnicianId()) {

            // 관리자 목록 조회에서만 허용
            if (!allowTechnicianFilter) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }

            dto.setTechnicianId(request.getTechnicianId());
        }


        // 6. 예약 상태
        if (request.hasStatus()) {

            try {

                dto.setStatus(MaintenanceScheduleStatus.valueOf(request.getStatus()));

            } catch (IllegalArgumentException ex) {

                throw new BusinessException(ErrorCode.INVALID_INPUT);
            }
        }


        // 7. 예약 검색 기간
        try {

            if (request.hasFromAt()) {

                dto.setFromAt(Instant.parse(request.getFromAt()));
            }

            if (request.hasToAt()) {

                dto.setToAt(Instant.parse(request.getToAt()));
            }

        } catch (DateTimeParseException ex) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 8. 페이지 번호
        int page = request.hasPage() ? request.getPage() : 0;

        // 9. 페이지 크기
        int size = request.hasSize() ? request.getSize() : DEFAULT_GRPC_PAGE_SIZE;


        // 10. gRPC 전용 페이지 범위 검증
        if (page < 0 || size < 1 || size > MAX_GRPC_PAGE_SIZE) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        dto.setPage(page);

        dto.setSize(size);

        // 11. 정렬 조건
        dto.setSort(request.hasSort() ? request.getSort() : "startAt,asc");

        // 12. 최종 DTO 반환
        return dto;
    }

    // ScheduleReadDTO → ScheduleItem 변환 메서드
    public ScheduleItem toScheduleItem(ScheduleReadDTO dto) {

        // 1. 필수 예약 정보
        var builder = ScheduleItem.newBuilder()
                .setScheduleId(dto.id())
                .setWorkOrderId(dto.workOrderId())
                .setWorkOrderTitle(dto.workOrderTitle())
                .setOrganizationId(dto.organizationId())
                .setLocationId(dto.locationId())
                .setWorkOrderStatus(dto.workOrderStatus().name())
                .setStartAt(dto.startAt().toString())
                .setEndAt(dto.endAt().toString())
                .setStatus(dto.status().name())
                .setCreatedAt(dto.createdAt().toString())
                .setUpdatedAt(dto.updatedAt().toString())
                .setCanCancel(dto.canCancel())
                .setOverdue(dto.overdue())
                .setDelayRisk(dto.delayRisk());

        // 2. 단지 정보
        if (dto.complexId() != null) {

            builder.setComplexId(dto.complexId());
        }


        // 3. 설비 정보
        if (dto.assetId() != null) {

            builder.setAssetId(dto.assetId());
        }


        // 4. 예약 확정 시각
        if (dto.confirmedAt() != null) {

            builder.setConfirmedAt(dto.confirmedAt().toString());
        }


        // 5. 예약 취소 시각
        if (dto.cancelledAt() != null) {

            builder.setCancelledAt(dto.cancelledAt().toString());
        }


        // 6. 방문 완료 시각
        if (dto.completedAt() != null) {

            builder.setCompletedAt(dto.completedAt().toString());
        }


        // 7. 방문 예약 요청사항
        if (dto.requestReason() != null) {

            builder.setRequestReason(dto.requestReason());
        }


        // 8. 방문 예약 취소 사유
        if (dto.cancellationReason() != null) {

            builder.setCancellationReason(dto.cancellationReason());
        }

        if (dto.technicianName() != null && !dto.technicianName().isBlank()) {
            builder.setTechnicianName(dto.technicianName());
        }
        if (dto.requestedByName() != null && !dto.requestedByName().isBlank()) {
            builder.setRequestedByName(dto.requestedByName());
        }

        // 9. 최종 응답 생성
        return builder.build();
    }


    // Spring Data Page → Protobuf 예약 목록
    // Page<ScheduleReadDTO> → SchedulePageResponse 변환
    private SchedulePageResponse toSchedulePageResponse(Page<ScheduleReadDTO> page) {

        // 1. 페이지 정보 설정
        var builder = SchedulePageResponse.newBuilder()
                .setPage(page.getNumber())
                .setSize(page.getSize())
                .setTotalElements(page.getTotalElements())
                .setTotalPages(page.getTotalPages())
                .setCheckedAt(Instant.now().toString());


        // 2. 개별 예약 정보 변환
        for (ScheduleReadDTO item : page.getContent()) {

            builder.addSchedules(toScheduleItem(item));
        }


        // 3. 최종 응답 반환
        return builder.build();
    }



    // 신고 예약 이력 DTO를 Protobuf로 변환
    private ReportBookingHistoryItem toReportBookingHistoryItem(ReportBookingHistoryDTO dto) {

        // 1. 필수 응답값 검증
        if (dto == null || dto.id() == null || dto.id() <= 0 || dto.status() == null || dto.startAt() == null || dto.endAt() == null || !dto.endAt().isAfter(
                dto.startAt())) {

            throw new IllegalStateException("Invalid report booking history item");
        }

        // 2. Protobuf 메시지 생성
        return ReportBookingHistoryItem.newBuilder().setScheduleId(dto.id()).setStatus(dto.status().name()).setStartAt(
                        dto.startAt().toString()).setEndAt(dto.endAt().toString()).build();
    }

    // 예약 제한 날짜 DTO를 Protobuf 응답으로 변환
    private ClosedDaysResponse toClosedDaysResponse(ClosedDaysResponseDTO dto) {

        // 1. 조회 대상 월
        YearMonth targetMonth = YearMonth.of(dto.year(), dto.month());

        // 2. 최대 응답 건수 검증
        if (dto.closedDays().size() > targetMonth.lengthOfMonth()) {

            throw new IllegalStateException("Invalid closed days count");
        }

        // 3. 기본 응답 생성
        var response = ClosedDaysResponse.newBuilder().setYear(dto.year()).setMonth(dto.month()).setCalendarReady(
                dto.calendarReady()).setCheckedAt(Instant.now().toString());

        // 4. 공휴일 데이터 마지막 정상 수집 시각
        if (dto.lastSuccessAt() != null) {

            response.setLastSuccessAt(dto.lastSuccessAt().toString());
        }

        // 5. 개별 예약 제한 날짜 변환
        for (ClosedDaysResponseDTO.ClosedDay item : dto.closedDays()) {

            // 내부 응답 유효성 검증
            if (item == null || item.date() == null || item.reason() == null || !YearMonth.from(item.date()).equals(
                    targetMonth)) {

                throw new IllegalStateException("Invalid closed day item");
            }

            // 기존 예약 제한 사유 검증
            if (!"HOLIDAY".equals(item.reason()) && !"WEEKEND".equals(item.reason())) {

                throw new IllegalStateException("Invalid closed day reason");
            }

            // 개별 예약 제한 날짜 생성
            var closedDay = ClosedDay.newBuilder().setDate(item.date().toString()).setReason(item.reason());

            // 공휴일 및 주말 명칭
            if (item.name() != null) {

                closedDay.setName(item.name());
            }

            response.addClosedDays(closedDay.build());
        }

        // 6. 최종 응답 반환
        return response.build();
    }
}