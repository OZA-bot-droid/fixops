package com.fixops.workorder.grpc;

import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ReportBookingState;
import com.fixops.workorder.booking.dto.ReportBookingContextDTO;
import com.fixops.workorder.booking.dto.ScheduleReadDTO;
import com.fixops.workorder.booking.dto.ScheduleSearchDTO;
import com.fixops.workorder.booking.service.AvailabilityService;
import com.fixops.workorder.booking.service.ScheduleQueryService;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.grpc.security.GrpcAuthInterceptor;
import com.fixops.workorder.grpc.service.ScheduleGrpcService;
import com.fixops.workorder.grpc.v1.AvailabilityRequest;
import com.fixops.workorder.grpc.v1.ReportBookingContextRequest;
import com.fixops.workorder.grpc.v1.ScheduleQueryServiceGrpc;
import com.fixops.workorder.grpc.v1.ScheduleSearchRequest;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.grpc.v1.GetScheduleRequest;
import com.fixops.workorder.booking.holiday.service.HolidayCalendarService;
import com.fixops.workorder.booking.dto.AvailabilityResponseDTO;
import com.fixops.workorder.booking.dto.AvailableSlotDTO;
import com.fixops.workorder.booking.dto.ReportBookingHistoryDTO;
import com.fixops.workorder.booking.holiday.dto.ClosedDaysResponseDTO;

import com.fixops.workorder.grpc.v1.WorkOrderSchedulesRequest;
import com.fixops.workorder.grpc.v1.ReportBookingHistoryRequest;
import com.fixops.workorder.grpc.v1.ClosedDaysRequest;
import io.grpc.*;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class ScheduleGrpcServiceTest {

    private static final String KEY = "test-only-key-0123456789012345678901234567890123";

    private Server server;

    private ManagedChannel channel;

    private AvailabilityService availabilityService;

    private ScheduleQueryService scheduleQueryService;

    private HolidayCalendarService holidayCalendarService;

    @BeforeEach
    void start() throws Exception {

        availabilityService = mock(AvailabilityService.class);

        scheduleQueryService = mock(ScheduleQueryService.class);

        holidayCalendarService = mock(HolidayCalendarService.class);

        String name = InProcessServerBuilder.generateName();

        server = InProcessServerBuilder.forName(name).directExecutor().addService(ServerInterceptors.intercept(
                new ScheduleGrpcService(availabilityService, scheduleQueryService, holidayCalendarService),
                new GrpcAuthInterceptor(KEY))).build().start();

        channel = InProcessChannelBuilder.forName(name)
                .directExecutor()
                .build();
    }

    @AfterEach
    void stop() {

        channel.shutdownNow();

        server.shutdownNow();
    }


    private ScheduleQueryServiceGrpc.ScheduleQueryServiceBlockingStub stub(String key) {

        Metadata headers = new Metadata();

        put(headers, "authorization", "Bearer test-token");
        put(headers, "x-fixops-service", "mcp");
        put(headers, "x-fixops-service-key", key);
        put(headers, "x-organization-id", "12");
        put(headers, "x-complex-id", "34");


        return ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers));
    }


    private static void put(Metadata headers, String name, String value) {

        headers.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value);
    }


    private AvailabilityRequest request(String date) {

        return AvailabilityRequest.newBuilder().setWorkOrderId(1).setDate(date).build();
    }


    // 잘못된 서비스 인증 키
    @Test
    void rejectsInvalidServiceKey() {

        var ex = assertThrows(StatusRuntimeException.class,
                              () -> stub("wrong").getAvailableSlots(request("2026-12-07")));

        assertEquals(Status.Code.UNAUTHENTICATED, ex.getStatus().getCode());

        verifyNoInteractions(availabilityService);
    }


    // 존재하지 않는 날짜
    @Test
    void rejectsInvalidDate() {

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getAvailableSlots(request("2026-02-30")));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());

        verifyNoInteractions(availabilityService);
    }


    // 조직 및 단지 권한 검증 결과 전달
    @Test
    void passesAuthenticatedScopeAndMapsDenied() {

        when(availabilityService.getAvailableSlotsForScope(1L, LocalDate.of(2026, 12, 7), "Bearer test-token", 12L,
                                                           34L)).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));


        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getAvailableSlots(request("2026-12-07")));


        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());


        verify(availabilityService).getAvailableSlotsForScope(1L, LocalDate.of(2026, 12, 7), "Bearer test-token", 12L,
                                                              34L);
    }

    @Test
    void rejectsMalformedScopeAndDuplicateMetadata() {
        for (String org : new String[]{null, "", "+12", "-1", "9223372036854775808"}) {
            Metadata headers = new Metadata();
            put(headers, "authorization", "Bearer test-token");
            put(headers, "x-fixops-service", "mcp");
            put(headers, "x-fixops-service-key", KEY);
            if (org != null) put(headers, "x-organization-id", org);
            var stub = ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers));
            assertEquals(Status.Code.INVALID_ARGUMENT, assertThrows(StatusRuntimeException.class,
                () -> stub.getAvailableSlots(request("2026-12-07"))).getStatus().getCode());
        }
        Metadata headers = new Metadata();
        put(headers, "authorization", "Bearer test-token");
        put(headers, "x-fixops-service", "mcp");
        put(headers, "x-fixops-service-key", KEY);
        put(headers, "x-organization-id", "12");
        put(headers, "x-organization-id", "13");
        var stub = ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
            MetadataUtils.newAttachHeadersInterceptor(headers));
        assertEquals(Status.Code.INVALID_ARGUMENT, assertThrows(StatusRuntimeException.class,
            () -> stub.getAvailableSlots(request("2026-12-07"))).getStatus().getCode());
        verifyNoInteractions(availabilityService);
    }

    @Test
    void rejectsInvalidConfiguredKeys() {
        for (String key : new String[]{null, "", "REPLACE_" + "x".repeat(48), "x".repeat(43)+" "}) {
            assertThrows(IllegalArgumentException.class, () -> new GrpcAuthInterceptor(key));
        }
    }


    // 신고 기반 예약 정보 정상 조회
    @Test
    void getsReportBookingContext() {

        // 1. 작업지시가 아직 없는 신고 DTO 생성
        ReportBookingContextDTO dto = mock(ReportBookingContextDTO.class);


        // 기본 신고 정보
        when(dto.reportId()).thenReturn(15L);

        when(dto.reportStatus()).thenReturn(ReportStatus.REPORTED);


        // 연결된 작업지시 정보 없음
        when(dto.workOrderId()).thenReturn(null);

        when(dto.workOrderTitle()).thenReturn(null);

        when(dto.workOrderStatus()).thenReturn(null);

        when(dto.estimatedDurationMinutes()).thenReturn(null);

        when(dto.bookingOwnerRole()).thenReturn(null);


        // 활성 예약 정보 없음
        when(dto.hasActiveSchedule()).thenReturn(false);

        when(dto.activeScheduleId()).thenReturn(null);

        when(dto.canRequestBooking()).thenReturn(false);


        // 표시 대상 예약 정보 없음
        when(dto.displayScheduleId()).thenReturn(null);

        when(dto.displayScheduleStatus()).thenReturn(null);

        when(dto.displayScheduleStartAt()).thenReturn(null);

        when(dto.displayScheduleEndAt()).thenReturn(null);


        // 예약 상태 정보
        when(dto.bookingState()).thenReturn(ReportBookingState.WAITING_ASSIGNMENT);

        when(dto.unavailableReason()).thenReturn("담당 기술자 배정을 기다리고 있습니다.");

        when(dto.scheduleHistoryCount()).thenReturn(0L);


        // 2. Query Service 응답 설정
        when(scheduleQueryService.getReportBookingContextForScope(15L, "Bearer test-token", 12L, 34L))
                .thenReturn(dto);


        // 3. gRPC 요청 실행
        var request = ReportBookingContextRequest.newBuilder().setReportId(15L).build();


        var response = stub(KEY).getReportBookingContext(request);


        // 4. 응답 검증
        assertEquals(15L, response.getReportId());

        assertEquals("REPORTED", response.getReportStatus());

        assertEquals("WAITING_ASSIGNMENT", response.getBookingState());

        assertFalse(response.getCanRequestBooking());

        assertFalse(response.getHasActiveSchedule());


        // optional 필드 미설정 검증
        assertFalse(response.hasWorkOrderId());

        assertFalse(response.hasWorkOrderTitle());
        assertFalse(response.hasTechnicianName());

        assertFalse(response.hasWorkOrderStatus());

        assertFalse(response.hasEstimatedDurationMinutes());

        assertFalse(response.hasBookingOwnerRole());

        assertFalse(response.hasActiveScheduleId());

        assertFalse(response.hasDisplayScheduleId());

        assertFalse(response.hasDisplayScheduleStatus());

        assertFalse(response.hasDisplayScheduleStartAt());

        assertFalse(response.hasDisplayScheduleEndAt());


        assertEquals("담당 기술자 배정을 기다리고 있습니다.", response.getUnavailableReason());

        assertEquals(0L, response.getScheduleHistoryCount());

        assertFalse(response.getCheckedAt().isBlank());


        // 5. 인증 범위 전달 검증
        verify(scheduleQueryService).getReportBookingContextForScope(15L, "Bearer test-token", 12L, 34L);
    }


    // 잘못된 신고 ID 차단
    @Test
    void rejectsInvalidReportId() {

        for (long reportId : new long[]{0L, -1L}) {

            var request = ReportBookingContextRequest.newBuilder().setReportId(reportId).build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getReportBookingContext(request));

            assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        }

        verifyNoInteractions(scheduleQueryService);
    }

    // 잘못된 서비스 키 차단
    // 신고 예약 조회의 서비스 인증 실패
    @Test
    void rejectsReportContextWithInvalidServiceKey() {

        var request = ReportBookingContextRequest.newBuilder().setReportId(15L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub("wrong").getReportBookingContext(request));

        assertEquals(Status.Code.UNAUTHENTICATED, ex.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // 조직 및 단지 접근 권한 오류
    // 신고 예약 조회의 범위 검증 실패 전달
    @Test
    void rejectsReportBookingContextOutsideScope() {

        when(scheduleQueryService.getReportBookingContextForScope(15L, "Bearer test-token", 12L, 34L))
                .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        var request = ReportBookingContextRequest.newBuilder().setReportId(15L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getReportBookingContext(request));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
    }

    // 존재하지 않는 신고 또는 다른 사람의 신고 같은 조회할 수 없는 신고
    @Test
    void rejectsUnavailableReportBookingContext() {

        when(scheduleQueryService.getReportBookingContextForScope(15L, "Bearer test-token", 12L, 34L))
                .thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        var request = ReportBookingContextRequest.newBuilder().setReportId(15L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getReportBookingContext(request));

        assertEquals(Status.Code.NOT_FOUND, ex.getStatus().getCode());
    }

    // 테스트용 방문 예약 DTO
    private ScheduleReadDTO scheduleListItem() {

        ScheduleReadDTO dto = mock(ScheduleReadDTO.class);


        // 기본 예약 정보
        when(dto.id()).thenReturn(32L);

        when(dto.workOrderId()).thenReturn(26L);

        when(dto.workOrderTitle()).thenReturn("욕실 누수 수리");
        when(dto.technicianName()).thenReturn("담당 기술자");
        when(dto.requestedByName()).thenReturn("예약 요청자");

        when(dto.organizationId()).thenReturn(12L);

        when(dto.complexId()).thenReturn(34L);

        when(dto.locationId()).thenReturn(55L);

        when(dto.assetId()).thenReturn(null);


        // 상태
        when(dto.workOrderStatus()).thenReturn(WorkOrderStatus.ASSIGNED);

        when(dto.status()).thenReturn(MaintenanceScheduleStatus.CONFIRMED);


        // 방문 예약 시간
        when(dto.startAt()).thenReturn(Instant.parse("2026-12-14T05:00:00Z"));

        when(dto.endAt()).thenReturn(Instant.parse("2026-12-14T06:00:00Z"));


        // 예약 등록 및 수정 시간
        when(dto.createdAt()).thenReturn(Instant.parse("2026-12-11T01:00:00Z"));

        when(dto.updatedAt()).thenReturn(Instant.parse("2026-12-11T01:00:00Z"));


        // 예약 확정 및 선택적 값
        when(dto.confirmedAt()).thenReturn(Instant.parse("2026-12-11T01:00:00Z"));

        when(dto.cancelledAt()).thenReturn(null);

        when(dto.completedAt()).thenReturn(null);

        when(dto.requestReason()).thenReturn(null);

        when(dto.cancellationReason()).thenReturn(null);


        // 권한 및 지연 정보
        when(dto.canCancel()).thenReturn(true);

        when(dto.overdue()).thenReturn(false);

        when(dto.delayRisk()).thenReturn(false);

        return dto;
    }

    @Test
    void reportBookingContextIncludesAuthorizedTechnicianName() {
        var dto = mock(ReportBookingContextDTO.class);
        when(dto.reportId()).thenReturn(15L);
        when(dto.reportStatus()).thenReturn(ReportStatus.ASSIGNED);
        when(dto.workOrderId()).thenReturn(26L);
        when(dto.workOrderTitle()).thenReturn("욕실 누수 수리");
        when(dto.workOrderStatus()).thenReturn(WorkOrderStatus.ASSIGNED);
        when(dto.technicianName()).thenReturn("담당 기술자");
        when(dto.bookingState()).thenReturn(ReportBookingState.WAITING_ASSIGNMENT);
        when(scheduleQueryService.getReportBookingContextForScope(15L, "Bearer test-token", 12L, 34L))
                .thenReturn(dto);
        var response = stub(KEY).getReportBookingContext(
                ReportBookingContextRequest.newBuilder().setReportId(15L).build());
        assertTrue(response.hasTechnicianName());
        assertEquals("담당 기술자", response.getTechnicianName());
    }

    // 관리자 방문 예약 목록 정상 조회
    @Test
    void listsSchedulesForAdmin() {

        // 1. 테스트용 방문 예약 목록 생성
        var page = new PageImpl<>(List.of(scheduleListItem()), PageRequest.of(0, 10), 1L);

        // 2. Query Service 응답 설정
        when(scheduleQueryService.getSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token"))).thenReturn(page);

        // 3. 방문 예약 목록 조회 요청
        var request = ScheduleSearchRequest.newBuilder().setTechnicianId(66L).setPage(0).setSize(10).build();

        // 4. gRPC 요청 실행
        var response = stub(KEY).listSchedules(request);

        // 5. 페이지 정보 검증
        assertEquals(1, response.getSchedulesCount());
        assertEquals(0, response.getPage());
        assertEquals(10, response.getSize());
        assertEquals(1L, response.getTotalElements());
        assertEquals(1, response.getTotalPages());

        assertFalse(response.getCheckedAt().isBlank());

        // 6. 방문 예약 응답 검증
        var schedule = response.getSchedules(0);

        assertEquals(32L, schedule.getScheduleId());
        assertEquals(26L, schedule.getWorkOrderId());
        assertEquals("욕실 누수 수리", schedule.getWorkOrderTitle());
        assertEquals("담당 기술자", schedule.getTechnicianName());
        assertEquals("예약 요청자", schedule.getRequestedByName());

        assertEquals(12L, schedule.getOrganizationId());
        assertEquals(34L, schedule.getComplexId());
        assertEquals(55L, schedule.getLocationId());

        assertEquals("ASSIGNED", schedule.getWorkOrderStatus());
        assertEquals("CONFIRMED", schedule.getStatus());

        assertEquals("2026-12-14T05:00:00Z", schedule.getStartAt());

        assertEquals("2026-12-14T06:00:00Z", schedule.getEndAt());

        // 7. 선택적 필드 검증
        assertFalse(schedule.hasAssetId());
        assertFalse(schedule.hasCancelledAt());
        assertFalse(schedule.hasCompletedAt());
        assertFalse(schedule.hasRequestReason());
        assertFalse(schedule.hasCancellationReason());

        assertTrue(schedule.hasConfirmedAt());
        assertTrue(schedule.getCanCancel());
        assertFalse(schedule.getOverdue());
        assertFalse(schedule.getDelayRisk());

        // 8. 인증 범위 및 검색 조건 전달 검증
        ArgumentCaptor<ScheduleSearchDTO> captor = ArgumentCaptor.forClass(ScheduleSearchDTO.class);

        verify(scheduleQueryService).getSchedules(captor.capture(), eq("Bearer test-token"));

        ScheduleSearchDTO dto = captor.getValue();

        assertEquals(12L, dto.getOrganizationId());
        assertEquals(34L, dto.getComplexId());
        assertEquals(66L, dto.getTechnicianId());

        // 9. 다른 역할의 조회 서비스 호출 방지
        verifyNoMoreInteractions(scheduleQueryService);
    }

    // 기술자 본인 방문 예약 목록 조회
    @Test
    void listsMySchedulesForTechnician() {

        var page = new PageImpl<>(List.of(scheduleListItem()), PageRequest.of(0, 10), 1L);

        when(scheduleQueryService.getMySchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token")))
                .thenReturn(page);

        var request = ScheduleSearchRequest.newBuilder().build();

        var response = stub(KEY).listMySchedules(request);

        assertEquals(1, response.getSchedulesCount());

        assertEquals(32L, response.getSchedules(0).getScheduleId());


        ArgumentCaptor<ScheduleSearchDTO> captor = ArgumentCaptor.forClass(ScheduleSearchDTO.class);

        verify(scheduleQueryService).getMySchedules(captor.capture(), eq("Bearer test-token"));

        ScheduleSearchDTO dto = captor.getValue();

        assertEquals(12L, dto.getOrganizationId());

        assertEquals(34L, dto.getComplexId());

        assertNull(dto.getTechnicianId());

        verifyNoMoreInteractions(scheduleQueryService);
    }


    // 요청자 본인 방문 예약 목록 조회
    @Test
    void listsRequestedSchedules() {

        var page = new PageImpl<>(List.of(scheduleListItem()), PageRequest.of(0, 10), 1L);

        when(scheduleQueryService.getRequestedSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token")))
                .thenReturn(page);

        var request = ScheduleSearchRequest.newBuilder().build();

        var response = stub(KEY).listRequestedSchedules(request);

        assertEquals(1, response.getSchedulesCount());

        assertEquals(1L, response.getTotalElements());

        assertEquals("CONFIRMED", response.getSchedules(0).getStatus());

        ArgumentCaptor<ScheduleSearchDTO> captor = ArgumentCaptor.forClass(ScheduleSearchDTO.class);

        verify(scheduleQueryService).getRequestedSchedules(captor.capture(), eq("Bearer test-token"));

        ScheduleSearchDTO dto = captor.getValue();

        assertEquals(12L, dto.getOrganizationId());

        assertEquals(34L, dto.getComplexId());

        assertNull(dto.getTechnicianId());

        verifyNoMoreInteractions(scheduleQueryService);
    }

    // 기술자 및 요청자 목록의 임의 기술자 검색 차단
    @Test
    void rejectsTechnicianFilterForPersonalLists() {

        var request = ScheduleSearchRequest.newBuilder().setTechnicianId(66L).build();

        var myError = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listMySchedules(request));

        assertEquals(Status.Code.INVALID_ARGUMENT, myError.getStatus().getCode());

        var requestedError = assertThrows(StatusRuntimeException.class,
                                          () -> stub(KEY).listRequestedSchedules(request));

        assertEquals(Status.Code.INVALID_ARGUMENT, requestedError.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // gRPC 페이지 크기 범위 검증
    @Test
    void rejectsInvalidSchedulePageSize() {

        for (int size : new int[]{-1, 0, 21, 100}) {

            var request = ScheduleSearchRequest.newBuilder()
                    .setSize(size)
                    .build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listSchedules(request));

            assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        }

        verifyNoInteractions(scheduleQueryService);
    }

    // 잘못된 예약 상태 검색 차단
    @Test
    void rejectsInvalidScheduleStatus() {

        var request = ScheduleSearchRequest.newBuilder().setStatus("INVALID_STATUS").build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listSchedules(request));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // 잘못된 예약 검색 시각 차단
    @Test
    void rejectsInvalidScheduleSearchTime() {

        var request = ScheduleSearchRequest.newBuilder().setFromAt("invalid-time").build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listSchedules(request));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // 예약 목록 접근 권한 실패 전달
    @Test
    void rejectsScheduleListAccessDenied() {

        when(scheduleQueryService.getSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token")))
                .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        var request = ScheduleSearchRequest.newBuilder().build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listSchedules(request));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());

        verify(scheduleQueryService).getSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token"));

        // 다른 역할의 API로 재호출하지 않음
        verifyNoMoreInteractions(scheduleQueryService);
    }

    // 예약이 없는 경우 정상 빈 목록 반환
    @Test
    void returnsEmptyScheduleList() {

        var page = new PageImpl<ScheduleReadDTO>(List.of(), PageRequest.of(0, 10), 0L);

        when(scheduleQueryService.getSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token")))
                .thenReturn(page);

        var request = ScheduleSearchRequest.newBuilder().build();

        var response = stub(KEY).listSchedules(request);

        assertEquals(0, response.getSchedulesCount());

        assertEquals(0L, response.getTotalElements());

        assertEquals(0, response.getTotalPages());

        assertEquals(0, response.getPage());

        assertEquals(10, response.getSize());
    }

    // 다른 조직 또는 단지의 예약 응답 차단
    @Test
    void rejectsScheduleListResponseOutsideScope() {

        for (boolean wrongOrganization : new boolean[]{true, false}) {

            ScheduleReadDTO dto = scheduleListItem();

            if (wrongOrganization) {

                when(dto.organizationId()).thenReturn(999L);

            } else {

                when(dto.complexId()).thenReturn(999L);
            }

            var page = new PageImpl<>(List.of(dto), PageRequest.of(0, 10), 1L);

            when(scheduleQueryService.getSchedules(any(ScheduleSearchDTO.class), eq("Bearer test-token")))
                    .thenReturn(page);

            var request = ScheduleSearchRequest.newBuilder().build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).listSchedules(request));

            assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
        }
    }

    // 방문 예약 상세 정상 조회
    @Test
    void getsSchedule() {

        ScheduleReadDTO dto = scheduleListItem();

        when(scheduleQueryService.getScheduleForScope(32L, "Bearer test-token", 12L, 34L)).thenReturn(dto);

        var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

        var response = stub(KEY).getSchedule(request);

        // 응답 존재 여부
        assertTrue(response.hasSchedule());
        assertFalse(response.getCheckedAt().isBlank());

        var schedule = response.getSchedule();

        // 기본 예약 정보
        assertEquals(32L, schedule.getScheduleId());
        assertEquals(26L, schedule.getWorkOrderId());
        assertEquals("욕실 누수 수리", schedule.getWorkOrderTitle());
        assertEquals("담당 기술자", schedule.getTechnicianName());
        assertEquals("예약 요청자", schedule.getRequestedByName());

        // 조직 및 단지 정보
        assertEquals(12L, schedule.getOrganizationId());
        assertTrue(schedule.hasComplexId());
        assertEquals(34L, schedule.getComplexId());

        // 위치 및 설비 정보
        assertEquals(55L, schedule.getLocationId());
        assertFalse(schedule.hasAssetId());

        // 예약 및 작업지시 상태
        assertEquals("ASSIGNED", schedule.getWorkOrderStatus());
        assertEquals("CONFIRMED", schedule.getStatus());

        // 방문 예약 시간
        assertEquals("2026-12-14T05:00:00Z", schedule.getStartAt());

        assertEquals("2026-12-14T06:00:00Z", schedule.getEndAt());

        // 선택적 필드
        assertTrue(schedule.hasConfirmedAt());
        assertFalse(schedule.hasCancelledAt());
        assertFalse(schedule.hasCompletedAt());
        assertFalse(schedule.hasRequestReason());
        assertFalse(schedule.hasCancellationReason());

        // 권한 및 지연 정보
        assertTrue(schedule.getCanCancel());
        assertFalse(schedule.getOverdue());
        assertFalse(schedule.getDelayRisk());

        // 인증 범위 전달
        verify(scheduleQueryService).getScheduleForScope(32L, "Bearer test-token", 12L, 34L);

        verifyNoMoreInteractions(scheduleQueryService);
    }


    // 잘못된 방문 예약 ID 차단
    @Test
    void rejectsInvalidScheduleId() {

        for (long scheduleId : new long[]{0L, -1L}) {

            var request = GetScheduleRequest.newBuilder().setScheduleId(scheduleId).build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getSchedule(request));

            assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        }

        verifyNoInteractions(scheduleQueryService);
    }

    // 잘못된 서비스 인증 키 차단
    @Test
    void rejectsScheduleDetailWithInvalidServiceKey() {

        var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub("wrong").getSchedule(request));

        assertEquals(Status.Code.UNAUTHENTICATED, ex.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // 방문 예약 상세 접근 권한 실패
    @Test
    void rejectsScheduleDetailAccessDenied() {

        when(scheduleQueryService.getScheduleForScope(32L, "Bearer test-token", 12L, 34L)).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getSchedule(request));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());

        verify(scheduleQueryService).getScheduleForScope(32L, "Bearer test-token", 12L, 34L);

        verifyNoMoreInteractions(scheduleQueryService);
    }

    // 존재하지 않는 방문 예약 조회
    @Test
    void rejectsUnavailableScheduleDetail() {

        when(scheduleQueryService.getScheduleForScope(999L, "Bearer test-token", 12L, 34L)).thenThrow(
                new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        var request = GetScheduleRequest.newBuilder().setScheduleId(999L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getSchedule(request));

        assertEquals(Status.Code.NOT_FOUND, ex.getStatus().getCode());
    }

    // 다른 조직 또는 단지의 방문 예약 응답 차단
    @Test
    void rejectsScheduleDetailResponseOutsideScope() {

        for (boolean wrongOrganization : new boolean[]{true, false}) {

            ScheduleReadDTO dto = scheduleListItem();

            if (wrongOrganization) {

                when(dto.organizationId()).thenReturn(999L);

            } else {

                when(dto.complexId()).thenReturn(999L);
            }

            when(scheduleQueryService.getScheduleForScope(32L, "Bearer test-token", 12L, 34L)).thenReturn(dto);

            var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getSchedule(request));

            assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
        }
    }

    // 요청 예약 ID와 응답 예약 ID 불일치 차단
    @Test
    void rejectsScheduleDetailResponseIdMismatch() {

        ScheduleReadDTO dto = scheduleListItem();

        when(dto.id()).thenReturn(999L);

        when(scheduleQueryService.getScheduleForScope(32L, "Bearer test-token", 12L, 34L)).thenReturn(dto);

        var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getSchedule(request));

        assertEquals(Status.Code.INTERNAL, ex.getStatus().getCode());
    }

    // 단지가 없는 일반 조직의 예약 상세 조회
    @Test
    void getsScheduleWithoutComplex() {

        // 1. 단지가 없는 예약 DTO 생성
        ScheduleReadDTO dto = scheduleListItem();

        when(dto.complexId()).thenReturn(null);

        // 2. Query Service 응답 설정
        when(scheduleQueryService.getScheduleForScope(32L, "Bearer test-token", 12L, null)).thenReturn(dto);

        // 3. 단지 ID가 없는 인증 Metadata
        Metadata headers = new Metadata();

        put(headers, "authorization", "Bearer test-token");
        put(headers, "x-fixops-service", "mcp");
        put(headers, "x-fixops-service-key", KEY);
        put(headers, "x-organization-id", "12");

        // x-complex-id는 전달하지 않음
        var organizationStub = ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers));

        // 4. 예약 상세 조회
        var request = GetScheduleRequest.newBuilder().setScheduleId(32L).build();

        var response = organizationStub.getSchedule(request);

        // 5. 응답 검증
        assertTrue(response.hasSchedule());

        assertEquals(32L, response.getSchedule().getScheduleId());

        assertEquals(12L, response.getSchedule().getOrganizationId());

        assertFalse(response.getSchedule().hasComplexId());

        // 6. 단지 ID가 null로 전달되었는지 검증
        verify(scheduleQueryService).getScheduleForScope(32L, "Bearer test-token", 12L, null);

        verifyNoMoreInteractions(scheduleQueryService);
    }


    @Test
    void getsAvailableSlots() {

        var date = LocalDate.of(2026, 12, 14);

        var startAt = Instant.parse("2026-12-14T05:00:00Z");

        var endAt = Instant.parse("2026-12-14T06:00:00Z");

        var dto = new AvailabilityResponseDTO(
                1L,
                66L,
                date,
                "Asia/Seoul",
                60,
                30,
                Instant.parse("2026-12-11T01:00:00Z"),
                List.of(
                        new AvailableSlotDTO(
                                "internal-slot-id",
                                startAt,
                                endAt
                        )
                ),
                null
        );

        when(availabilityService.getAvailableSlotsForScope(
                1L, date, "Bearer test-token", 12L, 34L
        )).thenReturn(dto);

        var response = stub(KEY).getAvailableSlots(
                request("2026-12-14")
        );

        assertEquals(1L, response.getWorkOrderId());
        assertEquals("2026-12-14", response.getDate());
        assertEquals("Asia/Seoul", response.getTimeZone());
        assertEquals(60, response.getDurationMinutes());
        assertEquals(1, response.getSlotsCount());

        var slot = response.getSlots(0);

        assertEquals(startAt.toString(), slot.getStartAt());
        assertEquals(endAt.toString(), slot.getEndAt());

        assertFalse(slot.getSlotId().isBlank());
        assertNotEquals("internal-slot-id", slot.getSlotId());
    }

    // 예약 가능 시간 정상 조회 및 응답 정합성
    @Test
    void rejectsAvailabilityResponseIdMismatch() {

        var date = LocalDate.of(2026, 12, 14);

        var dto = mock(AvailabilityResponseDTO.class);

        when(dto.workOrderId()).thenReturn(999L);
        when(dto.date()).thenReturn(date);
        when(dto.slots()).thenReturn(List.of());

        when(availabilityService.getAvailableSlotsForScope(1L, date, "Bearer test-token", 12L, 34L)).thenReturn(dto);

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getAvailableSlots(request("2026-12-14")));

        assertEquals(Status.Code.INTERNAL, ex.getStatus().getCode());
    }

    @Test
    void getsWorkOrderSchedules() {

        // 1. 테스트용 DTO를 먼저 생성
        ScheduleReadDTO dto = scheduleListItem();

        // 2. Query Service 응답 설정
        when(scheduleQueryService.getWorkOrderSchedulesForScope(26L, "Bearer test-token", 12L, 34L, 20)).thenReturn(
                List.of(dto));

        // 3. gRPC 요청 생성
        var request = WorkOrderSchedulesRequest.newBuilder().setWorkOrderId(26L).build();

        // 4. gRPC 호출
        var response = stub(KEY).getWorkOrderSchedules(request);

        // 5. 응답 검증
        assertEquals(26L, response.getWorkOrderId());

        assertEquals(1, response.getCount());

        assertEquals(1, response.getSchedulesCount());

        assertFalse(response.getTruncated());

        assertEquals(32L, response.getSchedules(0).getScheduleId());

        assertFalse(response.getCheckedAt().isBlank());

        // 6. 서비스 호출 검증
        verify(scheduleQueryService).getWorkOrderSchedulesForScope(26L, "Bearer test-token", 12L, 34L, 20);
    }

    @Test
    void truncatesWorkOrderSchedules() {

        var first = scheduleListItem();

        var second = scheduleListItem();

        when(second.id()).thenReturn(33L);

        when(scheduleQueryService.getWorkOrderSchedulesForScope(
                26L, "Bearer test-token", 12L, 34L, 1
        )).thenReturn(List.of(first, second));

        var response = stub(KEY).getWorkOrderSchedules(
                WorkOrderSchedulesRequest.newBuilder()
                        .setWorkOrderId(26L)
                        .setLimit(1)
                        .build()
        );

        assertEquals(1, response.getCount());
        assertEquals(1, response.getSchedulesCount());
        assertTrue(response.getTruncated());
    }


    @Test
    void rejectsInvalidWorkOrderScheduleHistoryLimit() {

        for (int limit : new int[]{0, -1, 101}) {

            var request = WorkOrderSchedulesRequest.newBuilder()
                    .setWorkOrderId(26L)
                    .setLimit(limit)
                    .build();

            var ex = assertThrows(
                    StatusRuntimeException.class,
                    () -> stub(KEY).getWorkOrderSchedules(request)
            );

            assertEquals(
                    Status.Code.INVALID_ARGUMENT,
                    ex.getStatus().getCode()
            );
        }

        verifyNoInteractions(scheduleQueryService);
    }

    // 작업지시별 방문 예약 이력
    @Test
    void rejectsWorkOrderScheduleHistoryOutsideScope() {

        var dto = scheduleListItem();

        when(dto.organizationId()).thenReturn(999L);

        when(scheduleQueryService.getWorkOrderSchedulesForScope(26L, "Bearer test-token", 12L, 34L, 20)).thenReturn(
                List.of(dto));

        var request = WorkOrderSchedulesRequest.newBuilder().setWorkOrderId(26L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getWorkOrderSchedules(request));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
    }

    // 신고별 방문 예약 이력
    @Test
    void getsReportBookingHistory() {

        var dto = new ReportBookingHistoryDTO(32L, MaintenanceScheduleStatus.CONFIRMED,
                Instant.parse("2026-12-14T05:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"));

        var page = new PageImpl<>(List.of(dto), PageRequest.of(0, 5), 1L);

        when(scheduleQueryService.getReportBookingHistoryForScope(15L, "Bearer test-token", 12L, 34L, 0, 5)).thenReturn(
                page);

        var response = stub(KEY).getReportBookingHistory(
                ReportBookingHistoryRequest.newBuilder().setReportId(15L).build());

        assertEquals(15L, response.getReportId());
        assertEquals(0, response.getPage());
        assertEquals(5, response.getSize());
        assertEquals(1L, response.getTotalElements());
        assertEquals(1, response.getSchedulesCount());

        var item = response.getSchedules(0);

        assertEquals(32L, item.getScheduleId());
        assertEquals("CONFIRMED", item.getStatus());
    }

    @Test
    void rejectsReportBookingHistoryAccessDenied() {

        when(scheduleQueryService.getReportBookingHistoryForScope(15L, "Bearer test-token", 12L, 34L, 0, 5)).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getReportBookingHistory(
                ReportBookingHistoryRequest.newBuilder().setReportId(15L).build()));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
    }

    @Test
    void rejectsInvalidReportBookingHistorySize() {

        var request = ReportBookingHistoryRequest.newBuilder().setReportId(15L).setPage(0).setSize(21).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getReportBookingHistory(request));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());

        verifyNoInteractions(scheduleQueryService);
    }

    // 월별 방문 예약 제한 날짜 조회
    @Test
    void getsClosedDays() {

        var dto = new ClosedDaysResponseDTO(2026, 12, true, Instant.parse("2026-12-11T00:00:00Z"),
                List.of(new ClosedDaysResponseDTO.ClosedDay(LocalDate.of(2026, 12, 12), "WEEKEND", "토요일"),
                        new ClosedDaysResponseDTO.ClosedDay(LocalDate.of(2026, 12, 25), "HOLIDAY", "기독탄신일")));

        when(holidayCalendarService.getClosedDays(2026, 12, 12L, 34L, 55L, "Bearer test-token")).thenReturn(dto);

        var response = stub(KEY).getClosedDays(
                ClosedDaysRequest.newBuilder().setYear(2026).setMonth(12).setLocationId(55L).build());

        assertEquals(2026, response.getYear());
        assertEquals(12, response.getMonth());
        assertTrue(response.getCalendarReady());
        assertTrue(response.hasLastSuccessAt());
        assertEquals(2, response.getClosedDaysCount());

        assertEquals("WEEKEND", response.getClosedDays(0).getReason());

        assertEquals("기독탄신일", response.getClosedDays(1).getName());

        assertFalse(response.getCheckedAt().isBlank());
    }

    @Test
    void getsClosedDaysWithoutCalendarData() {

        var dto = new ClosedDaysResponseDTO(2026, 12, false, null, List.of());

        when(holidayCalendarService.getClosedDays(2026, 12, 12L, 34L, null, "Bearer test-token")).thenReturn(dto);

        var response = stub(KEY).getClosedDays(ClosedDaysRequest.newBuilder().setYear(2026).setMonth(12).build());

        assertFalse(response.getCalendarReady());
        assertFalse(response.hasLastSuccessAt());
        assertEquals(0, response.getClosedDaysCount());
    }

    @Test
    void rejectsInvalidClosedDaysMonth() {

        for (int month : new int[]{0, -1, 13}) {

            var request = ClosedDaysRequest.newBuilder().setYear(2026).setMonth(month).build();

            var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getClosedDays(request));

            assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
        }

        verifyNoInteractions(holidayCalendarService);
    }

    @Test
    void rejectsClosedDaysAccessDenied() {

        when(holidayCalendarService.getClosedDays(2026, 12, 12L, 34L, 55L, "Bearer test-token")).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        var request = ClosedDaysRequest.newBuilder().setYear(2026).setMonth(12).setLocationId(55L).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getClosedDays(request));

        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());
    }

    @Test
    void rejectsClosedDaysWithInvalidServiceKey() {

        var request = ClosedDaysRequest.newBuilder().setYear(2026).setMonth(12).build();

        var ex = assertThrows(StatusRuntimeException.class, () -> stub("wrong").getClosedDays(request));

        assertEquals(Status.Code.UNAUTHENTICATED, ex.getStatus().getCode());

        verifyNoInteractions(holidayCalendarService);
    }


}
