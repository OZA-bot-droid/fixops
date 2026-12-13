package com.fixops.workorder.grpc;

import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import com.fixops.workorder.booking.dto.ScheduleSaveDTO;
import com.fixops.workorder.booking.dto.ScheduleCancelDTO;
import com.fixops.workorder.booking.dto.ScheduleReadDTO;

import com.fixops.workorder.booking.service.AvailabilityService;
import com.fixops.workorder.booking.service.BookingIdempotencyService;
import com.fixops.workorder.booking.service.MaintenanceScheduleService;
import com.fixops.workorder.booking.service.ScheduleQueryService;

import com.fixops.workorder.booking.holiday.service.HolidayCalendarService;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.grpc.config.GrpcServerConfig;
import com.fixops.workorder.grpc.security.GrpcAuthInterceptor;

import com.fixops.workorder.grpc.service.ScheduleGrpcService;
import com.fixops.workorder.grpc.service.ScheduleCommandGrpcService;

import com.fixops.workorder.grpc.v1.CreateScheduleRequest;
import com.fixops.workorder.grpc.v1.CancelScheduleRequest;
import com.fixops.workorder.grpc.v1.ScheduleCommandServiceGrpc;
import com.fixops.workorder.grpc.v1.ScheduleQueryServiceGrpc;

import com.fixops.workorder.workorder.domain.WorkOrderStatus;

import io.grpc.*;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.api.function.Executable;

import org.mockito.ArgumentCaptor;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduleCommandGrpcServiceTest {

    private static final String KEY = "test-only-key-0123456789012345678901234567890123";

    private static final String BEARER = "Bearer test-token";

    private static final String TOKEN = "test-confirmation-token";

    private static final String REQUEST_KEY = "request-001";

    private static final Long ORGANIZATION_ID = 12L;

    private static final Long COMPLEX_ID = 34L;

    private static final Long WORK_ORDER_ID = 26L;

    private static final Long SCHEDULE_ID = 32L;

    private static final Instant START_AT = Instant.parse("2026-12-14T05:00:00Z");

    private static final Instant END_AT = Instant.parse("2026-12-14T06:00:00Z");

    private static final Instant CREATED_AT = Instant.parse("2026-12-12T01:00:00Z");

    private static final Instant CANCELLED_AT = Instant.parse("2026-12-12T02:00:00Z");

    private Server server;

    private ManagedChannel channel;

    private MaintenanceScheduleService maintenanceScheduleService;

    private ScheduleQueryService scheduleQueryService;

    private ScheduleGrpcService scheduleGrpcService;

    private ScheduleCommandGrpcService commandService;

    private static void put(Metadata headers, String name, String value) {

        headers.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value);
    }

    @BeforeEach
    void start() throws Exception {

        maintenanceScheduleService = mock(MaintenanceScheduleService.class);

        scheduleQueryService = mock(ScheduleQueryService.class);

        // 실제 조회 응답 변환기 사용
        scheduleGrpcService = new ScheduleGrpcService(mock(AvailabilityService.class), scheduleQueryService,
                mock(HolidayCalendarService.class));

        // 실제 변경 RPC 서비스 생성
        commandService = new ScheduleCommandGrpcService(maintenanceScheduleService, scheduleQueryService,
                scheduleGrpcService, JsonMapper.builder().build());

        String name = InProcessServerBuilder.generateName();

        server = InProcessServerBuilder.forName(name).directExecutor().addService(
                ServerInterceptors.intercept(commandService, new GrpcAuthInterceptor(KEY))).build().start();

        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }

    @AfterEach
    void stop() {

        if (channel != null) {

            channel.shutdownNow();
        }

        if (server != null) {

            server.shutdownNow();
        }
    }

    // 인증 Metadata 구성
    private Metadata headers(String serviceKey) {

        Metadata headers = new Metadata();

        put(headers, "authorization", BEARER);

        put(headers, "x-fixops-service", "mcp");

        put(headers, "x-fixops-service-key", serviceKey);

        put(headers, "x-organization-id", "12");

        put(headers, "x-complex-id", "34");

        return headers;
    }

    private ScheduleCommandServiceGrpc.ScheduleCommandServiceBlockingStub stub(String serviceKey) {

        return ScheduleCommandServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers(serviceKey))).withDeadlineAfter(5, TimeUnit.SECONDS);
    }

    // 정상 등록 요청
    private CreateScheduleRequest createRequest() {

        return CreateScheduleRequest.newBuilder().setWorkOrderId(WORK_ORDER_ID).setStartAt(
                START_AT.toString()).setEndAt(END_AT.toString()).setReason("방문 요청").setIdempotencyKey(
                REQUEST_KEY).setConfirmationToken(TOKEN).build();
    }

    // 정상 취소 요청
    private CancelScheduleRequest cancelRequest() {

        return CancelScheduleRequest.newBuilder().setScheduleId(SCHEDULE_ID).setReason("일정 변경").setIdempotencyKey(
                REQUEST_KEY).setConfirmationToken(TOKEN).build();
    }

    // 기존 서비스 JSON 응답 생성
    private BookingIdempotencyService.StoredResponse storedResponse(int httpStatus, long scheduleId, long workOrderId,
                                                                    String status) {

        String body = """
                {
                  "success": true,
                  "data": {
                    "id": %d,
                    "workOrderId": %d,
                    "status": "%s"
                  }
                }
                """.formatted(scheduleId, workOrderId, status);

        return new BookingIdempotencyService.StoredResponse(httpStatus, body);
    }

    // 등록 또는 취소 이후 최신 예약 상세 DTO
    private ScheduleReadDTO scheduleDTO(MaintenanceScheduleStatus status) {

        ScheduleReadDTO dto = mock(ScheduleReadDTO.class);

        when(dto.id()).thenReturn(SCHEDULE_ID);

        when(dto.workOrderId()).thenReturn(WORK_ORDER_ID);

        when(dto.organizationId()).thenReturn(ORGANIZATION_ID);

        when(dto.complexId()).thenReturn(COMPLEX_ID);

        when(dto.locationId()).thenReturn(55L);

        when(dto.workOrderTitle()).thenReturn("욕실 누수 수리");

        when(dto.workOrderStatus()).thenReturn(WorkOrderStatus.ASSIGNED);

        when(dto.status()).thenReturn(status);

        when(dto.startAt()).thenReturn(START_AT);

        when(dto.endAt()).thenReturn(END_AT);

        when(dto.createdAt()).thenReturn(CREATED_AT);

        when(dto.confirmedAt()).thenReturn(CREATED_AT);

        if (status == MaintenanceScheduleStatus.CANCELLED) {

            when(dto.updatedAt()).thenReturn(CANCELLED_AT);

            when(dto.cancelledAt()).thenReturn(CANCELLED_AT);

            when(dto.cancellationReason()).thenReturn("일정 변경");

            when(dto.canCancel()).thenReturn(false);
        } else {

            when(dto.updatedAt()).thenReturn(CREATED_AT);

            when(dto.requestReason()).thenReturn("방문 요청");

            when(dto.canCancel()).thenReturn(true);
        }

        return dto;
    }

    private void prepareCreateResponse() {

        var result = storedResponse(201, SCHEDULE_ID, WORK_ORDER_ID, "CONFIRMED");

        when(maintenanceScheduleService.createScheduleForScope(any(ScheduleSaveDTO.class), eq(BEARER), eq(REQUEST_KEY),
                eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenReturn(result);
    }

    private void prepareCancelResponse() {

        var result = storedResponse(200, SCHEDULE_ID, WORK_ORDER_ID, "CANCELLED");

        when(maintenanceScheduleService.cancelScheduleForScope(eq(SCHEDULE_ID), any(ScheduleCancelDTO.class),
                eq(BEARER), eq(REQUEST_KEY), eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenReturn(result);
    }

    private void prepareLatestSchedule(MaintenanceScheduleStatus status) {

        var dto = scheduleDTO(status);

        when(scheduleQueryService.getScheduleForScope(SCHEDULE_ID, BEARER, ORGANIZATION_ID, COMPLEX_ID)).thenReturn(
                dto);
    }

    private void assertStatus(Status.Code expected, Executable action) {

        var ex = assertThrows(StatusRuntimeException.class, action);

        assertEquals(expected, ex.getStatus().getCode());
    }

    // =====================================
    // 1. 정상 방문 예약 등록
    // =====================================

    @Test
    void createsSchedule() {

        prepareCreateResponse();

        prepareLatestSchedule(MaintenanceScheduleStatus.CONFIRMED);

        var response = stub(KEY).createSchedule(createRequest());

        assertTrue(response.hasSchedule());

        var item = response.getSchedule();

        assertEquals(SCHEDULE_ID.longValue(), item.getScheduleId());

        assertEquals(WORK_ORDER_ID.longValue(), item.getWorkOrderId());

        assertEquals("CONFIRMED", item.getStatus());

        assertEquals(START_AT.toString(), item.getStartAt());

        assertEquals(END_AT.toString(), item.getEndAt());

        assertTrue(item.getCanCancel());

        assertFalse(response.getProcessedAt().isBlank());

        // 요청 DTO 및 인증 정보 전달 검증
        ArgumentCaptor<ScheduleSaveDTO> captor = ArgumentCaptor.forClass(ScheduleSaveDTO.class);

        verify(maintenanceScheduleService).createScheduleForScope(captor.capture(), eq(BEARER), eq(REQUEST_KEY),
                eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN));

        var dto = captor.getValue();

        assertEquals(WORK_ORDER_ID, dto.getWorkOrderId());

        assertEquals(START_AT, dto.getStartAt());

        assertEquals(END_AT, dto.getEndAt());

        assertEquals("방문 요청", dto.getReason());

        verify(scheduleQueryService).getScheduleForScope(SCHEDULE_ID, BEARER, ORGANIZATION_ID, COMPLEX_ID);
    }

    // =====================================
    // 2. 정상 방문 예약 취소
    // =====================================

    @Test
    void cancelsSchedule() {

        prepareCancelResponse();

        prepareLatestSchedule(MaintenanceScheduleStatus.CANCELLED);

        var response = stub(KEY).cancelSchedule(cancelRequest());

        assertTrue(response.hasSchedule());

        var item = response.getSchedule();

        assertEquals(SCHEDULE_ID.longValue(), item.getScheduleId());

        assertEquals("CANCELLED", item.getStatus());

        assertTrue(item.hasCancelledAt());

        assertEquals(CANCELLED_AT.toString(), item.getCancelledAt());

        assertEquals("일정 변경", item.getCancellationReason());

        assertFalse(item.getCanCancel());

        assertFalse(response.getProcessedAt().isBlank());

        ArgumentCaptor<ScheduleCancelDTO> captor = ArgumentCaptor.forClass(ScheduleCancelDTO.class);

        verify(maintenanceScheduleService).cancelScheduleForScope(eq(SCHEDULE_ID), captor.capture(), eq(BEARER),
                eq(REQUEST_KEY), eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN));

        assertEquals("일정 변경", captor.getValue().getReason());

        verify(scheduleQueryService).getScheduleForScope(SCHEDULE_ID, BEARER, ORGANIZATION_ID, COMPLEX_ID);
    }

    // =====================================
    // 3. 잘못된 서비스 인증 키
    // =====================================

    @Test
    void rejectsInvalidServiceKey() {

        assertStatus(Status.Code.UNAUTHENTICATED, () -> stub("wrong").createSchedule(createRequest()));

        assertStatus(Status.Code.UNAUTHENTICATED, () -> stub("wrong").cancelSchedule(cancelRequest()));

        verifyNoInteractions(maintenanceScheduleService, scheduleQueryService);
    }

    // =====================================
    // 4. 사용자 최종 확인 증표 누락
    // =====================================

    @Test
    void rejectsMissingConfirmationToken() {

        var create = createRequest().toBuilder().clearConfirmationToken().build();

        var cancel = cancelRequest().toBuilder().clearConfirmationToken().build();

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).createSchedule(create));

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).cancelSchedule(cancel));

        verifyNoInteractions(maintenanceScheduleService, scheduleQueryService);
    }

    // =====================================
    // 5. 잘못된 예약 등록 요청
    // =====================================

    @Test
    void rejectsInvalidCreateRequest() {

        var invalidDate = createRequest().toBuilder().setStartAt("invalid-date").build();

        var invalidEnd = createRequest().toBuilder().setEndAt(START_AT.toString()).build();

        var invalidId = createRequest().toBuilder().setWorkOrderId(0).build();

        var invalidKey = createRequest().toBuilder().clearIdempotencyKey().build();

        for (var request : new CreateScheduleRequest[]{invalidDate, invalidEnd, invalidId, invalidKey}) {

            assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub(KEY).createSchedule(request));
        }

        verifyNoInteractions(maintenanceScheduleService, scheduleQueryService);
    }

    // =====================================
    // 6. 잘못된 예약 취소 요청
    // =====================================

    @Test
    void rejectsInvalidCancelRequest() {

        var invalidId = cancelRequest().toBuilder().setScheduleId(0).build();

        var invalidReason = cancelRequest().toBuilder().clearReason().build();

        var invalidKey = cancelRequest().toBuilder().clearIdempotencyKey().build();

        for (var request : new CancelScheduleRequest[]{invalidId, invalidReason, invalidKey}) {

            assertStatus(Status.Code.INVALID_ARGUMENT, () -> stub(KEY).cancelSchedule(request));
        }

        verifyNoInteractions(maintenanceScheduleService, scheduleQueryService);
    }

    // =====================================
    // 7. 예약 변경 권한 및 확인 증표 거부
    // =====================================

    @Test
    void rejectsMutationAccessDenied() {

        when(maintenanceScheduleService.createScheduleForScope(any(ScheduleSaveDTO.class), eq(BEARER), eq(REQUEST_KEY),
                eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        when(maintenanceScheduleService.cancelScheduleForScope(eq(SCHEDULE_ID), any(ScheduleCancelDTO.class),
                eq(BEARER), eq(REQUEST_KEY), eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).createSchedule(createRequest()));

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).cancelSchedule(cancelRequest()));

        verifyNoInteractions(scheduleQueryService);
    }

    // =====================================
    // 8. 내부 의존 서비스 장애
    // =====================================

    @Test
    void rejectsUnavailableMutationService() {

        when(maintenanceScheduleService.createScheduleForScope(any(ScheduleSaveDTO.class), eq(BEARER), eq(REQUEST_KEY),
                eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenThrow(
                new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE));

        assertStatus(Status.Code.UNAVAILABLE, () -> stub(KEY).createSchedule(createRequest()));

        verifyNoInteractions(scheduleQueryService);
    }

    // =====================================
    // 9. 등록 응답의 작업지시 ID 불일치
    // =====================================

    @Test
    void rejectsCreatedWorkOrderIdMismatch() {

        var result = storedResponse(201, SCHEDULE_ID, 999L, "CONFIRMED");

        when(maintenanceScheduleService.createScheduleForScope(any(ScheduleSaveDTO.class), eq(BEARER), eq(REQUEST_KEY),
                eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenReturn(result);

        assertStatus(Status.Code.INTERNAL, () -> stub(KEY).createSchedule(createRequest()));

        verifyNoInteractions(scheduleQueryService);
    }

    // =====================================
    // 10. 취소 응답이 CANCELLED가 아닌 경우
    // =====================================

    @Test
    void rejectsInvalidCancelledResponseStatus() {

        var result = storedResponse(200, SCHEDULE_ID, WORK_ORDER_ID, "CONFIRMED");

        when(maintenanceScheduleService.cancelScheduleForScope(eq(SCHEDULE_ID), any(ScheduleCancelDTO.class),
                eq(BEARER), eq(REQUEST_KEY), eq(ORGANIZATION_ID), eq(COMPLEX_ID), eq(TOKEN))).thenReturn(result);

        assertStatus(Status.Code.INTERNAL, () -> stub(KEY).cancelSchedule(cancelRequest()));

        verifyNoInteractions(scheduleQueryService);
    }

    // =====================================
    // 11. 변경 이후 조회 응답 범위 불일치
    // =====================================

    @Test
    void rejectsMutationResponseOutsideScope() {

        prepareCreateResponse();

        prepareCancelResponse();

        var created = scheduleDTO(MaintenanceScheduleStatus.CONFIRMED);

        var cancelled = scheduleDTO(MaintenanceScheduleStatus.CANCELLED);

        when(created.organizationId()).thenReturn(999L);

        when(cancelled.complexId()).thenReturn(999L);

        when(scheduleQueryService.getScheduleForScope(SCHEDULE_ID, BEARER, ORGANIZATION_ID, COMPLEX_ID)).thenReturn(
                created, cancelled);

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).createSchedule(createRequest()));

        assertStatus(Status.Code.PERMISSION_DENIED, () -> stub(KEY).cancelSchedule(cancelRequest()));
    }

    // =====================================
    // 12. 이미 취소된 예약의 잘못된 응답
    // =====================================

    @Test
    void rejectsCancelledScheduleWithCanCancel() {

        prepareCancelResponse();

        var dto = scheduleDTO(MaintenanceScheduleStatus.CANCELLED);

        // 취소 완료 이후에도 취소 가능 상태로 반환
        when(dto.canCancel()).thenReturn(true);

        when(scheduleQueryService.getScheduleForScope(SCHEDULE_ID, BEARER, ORGANIZATION_ID, COMPLEX_ID)).thenReturn(
                dto);

        assertStatus(Status.Code.INTERNAL, () -> stub(KEY).cancelSchedule(cancelRequest()));
    }

    // =====================================
    // 13. 변경 RPC 비활성화 및 활성화
    // =====================================

    @Test
    void respectsCommandServiceEnabled() throws Exception {

        GrpcServerConfig config = new GrpcServerConfig();

        for (boolean enabled : new boolean[]{false, true}) {

            // 0번 포트: 사용 가능한 포트 자동 할당
            try (var handle = config.grpcServer(scheduleGrpcService, commandService, "127.0.0.1", 0, KEY, enabled)) {

                var registeredServices = handle.server().getServices().stream().map(
                        service -> service.getServiceDescriptor().getName()).toList();

                assertTrue(registeredServices.contains(ScheduleQueryServiceGrpc.SERVICE_NAME));

                assertEquals(enabled, registeredServices.contains(ScheduleCommandServiceGrpc.SERVICE_NAME));

                if (!enabled) {

                    ManagedChannel testChannel = ManagedChannelBuilder.forAddress("127.0.0.1",
                            handle.server().getPort()).usePlaintext().build();

                    try {

                        var disabledStub = ScheduleCommandServiceGrpc.newBlockingStub(testChannel).withInterceptors(
                                MetadataUtils.newAttachHeadersInterceptor(headers(KEY))).withDeadlineAfter(5,
                                TimeUnit.SECONDS);

                        assertStatus(Status.Code.UNIMPLEMENTED, () -> disabledStub.createSchedule(createRequest()));

                        assertStatus(Status.Code.UNIMPLEMENTED, () -> disabledStub.cancelSchedule(cancelRequest()));
                    } finally {

                        testChannel.shutdownNow();
                    }
                }
            }
        }

        verifyNoInteractions(maintenanceScheduleService);
    }
}