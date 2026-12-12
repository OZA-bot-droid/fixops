package com.fixops.workorder.grpc;

import com.fixops.workorder.booking.domain.BookingIdempotency;
import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;

import com.fixops.workorder.booking.dto.ScheduleSaveDTO;
import com.fixops.workorder.booking.dto.ScheduleCancelDTO;

import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.booking.policy.BookingDeadlinePolicy;

import com.fixops.workorder.booking.repository.*;
import com.fixops.workorder.booking.service.*;
import com.fixops.workorder.booking.util.BookingRequestHashGenerator;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.grpc.security.BookingConfirmationVerifier;

import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;

import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingGrpcMutationTest {

    private static final Instant NOW = Instant.parse("2026-12-12T01:00:00Z");

    private static final String BEARER = "Bearer test-token";

    private static final String REQUEST_KEY = "request-001";

    private static final Long ORGANIZATION_ID = 12L;

    private static final Long COMPLEX_ID = 34L;

    private static final Long WORK_ORDER_ID = 26L;

    private static final Long SCHEDULE_ID = 32L;

    private static final Long ACTOR_ID = 66L;

    private MaintenanceScheduleRepository schedules;

    private ScheduleProposalRepository proposals;

    private WorkOrderRepository orders;

    private BookingIdempotencyRepository idempotencyRepository;

    private BookingAccessPolicy accessPolicy;

    private BookingLockService lockService;

    private BookingRequestHashGenerator hashes;

    private MaintenanceScheduleService service;

    private WorkOrder workOrder;

    private MaintenanceSchedule schedule;

    @BeforeEach
    void start() {

        schedules = mock(MaintenanceScheduleRepository.class);

        proposals = mock(ScheduleProposalRepository.class);

        orders = mock(WorkOrderRepository.class);

        idempotencyRepository = mock(BookingIdempotencyRepository.class);

        accessPolicy = mock(BookingAccessPolicy.class);

        lockService = mock(BookingLockService.class);

        hashes = new BookingRequestHashGenerator();

        workOrder = mock(WorkOrder.class);

        when(workOrder.getId()).thenReturn(WORK_ORDER_ID);
        when(workOrder.getOrganizationId()).thenReturn(ORGANIZATION_ID);
        when(workOrder.getComplexId()).thenReturn(COMPLEX_ID);
        when(workOrder.getAssignedTo()).thenReturn(66L);

        when(workOrder.getStatus()).thenReturn(WorkOrderStatus.ASSIGNED);

        when(workOrder.getEstimatedDurationMinutes()).thenReturn(60);

        when(orders.findByIdForUpdate(WORK_ORDER_ID)).thenReturn(Optional.of(workOrder));

        schedule = MaintenanceSchedule.builder().id(SCHEDULE_ID).workOrderId(WORK_ORDER_ID).technicianId(
                66L).requestedBy(ACTOR_ID).startAt(Instant.parse("2026-12-14T05:00:00Z")).endAt(
                Instant.parse("2026-12-14T06:00:00Z")).status(MaintenanceScheduleStatus.CONFIRMED).confirmedAt(
                NOW).build();

        when(lockService.lockSchedule(SCHEDULE_ID)).thenReturn(
                new BookingLockService.LockedSchedule(workOrder, schedule));

        when(accessPolicy.requireCreateSchedule(BEARER, workOrder)).thenReturn(ACTOR_ID);

        when(accessPolicy.requireCancelSchedule(BEARER, workOrder, schedule)).thenReturn(ACTOR_ID);

        var verifier = new BookingConfirmationVerifier(Base64.getEncoder().encodeToString(new byte[32]));

        service = new MaintenanceScheduleService(schedules, proposals, orders,
                new BookingIdempotencyService(idempotencyRepository), lockService, hashes,
                mock(BookingDeadlinePolicy.class), accessPolicy, JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneOffset.UTC), verifier);
    }

    private ScheduleSaveDTO createDTO() {

        ScheduleSaveDTO dto = new ScheduleSaveDTO();

        dto.setWorkOrderId(WORK_ORDER_ID);

        dto.setStartAt(Instant.parse("2026-12-14T05:00:00Z"));

        dto.setEndAt(Instant.parse("2026-12-14T06:00:00Z"));

        dto.setReason("방문 요청");

        return dto;
    }

    private ScheduleCancelDTO cancelDTO() {

        ScheduleCancelDTO dto = new ScheduleCancelDTO();

        dto.setReason("일정 변경");

        return dto;
    }

    private String token(String operation, Long resourceId, String requestHash) throws Exception {

        return BookingConfirmationVerifierTest.sign(operation, ACTOR_ID, ORGANIZATION_ID, COMPLEX_ID, resourceId,
                REQUEST_KEY, requestHash, NOW.plusSeconds(120));
    }

    private void assertDenied(org.junit.jupiter.api.function.Executable action) {

        var ex = assertThrows(BusinessException.class, action);

        assertEquals(ErrorCode.ORG_ACCESS_DENIED, ex.getErrorCode());
    }

    // DB에 최초 요청이 저장되고 이후 동일 키가 조회되는 상황 모사
    private void prepareIdempotency(String operation, String requestHash) {

        BookingIdempotency saved = BeanUtils.instantiateClass(BookingIdempotency.class);

        ReflectionTestUtils.setField(saved, "workOrderId", WORK_ORDER_ID);

        ReflectionTestUtils.setField(saved, "requestHash", requestHash);

        when(idempotencyRepository.insertIfAbsent(WORK_ORDER_ID, ORGANIZATION_ID, ACTOR_ID, operation, REQUEST_KEY,
                requestHash, NOW)).thenReturn(1, 0);

        when(idempotencyRepository.findByOrganizationIdAndActorIdAndOperationAndRequestKey(ORGANIZATION_ID, ACTOR_ID,
                operation, REQUEST_KEY)).thenReturn(Optional.of(saved));
    }

    @Test
    void rejectsCreateWithoutConfirmation() {

        assertDenied(() -> service.createScheduleForScope(createDTO(), BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                ""));

        verifyNoInteractions(idempotencyRepository);

        verify(schedules, never()).saveAndFlush(any(MaintenanceSchedule.class));
    }

    @Test
    void rejectsCreateWithModifiedReason() throws Exception {

        var dto = createDTO();

        String confirmationToken = token(BookingIdempotencyService.CREATE_SCHEDULE, WORK_ORDER_ID,
                hashes.generateScheduleHash(dto));

        // 승인된 예약 요청사항 변경
        dto.setReason("승인되지 않은 요청사항");

        assertDenied(() -> service.createScheduleForScope(dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                confirmationToken));

        verifyNoInteractions(idempotencyRepository);

        verify(schedules, never()).saveAndFlush(any(MaintenanceSchedule.class));
    }

    @Test
    void rejectsCreateOutsideOrganization() {

        assertDenied(() -> service.createScheduleForScope(createDTO(), BEARER, REQUEST_KEY, 999L, COMPLEX_ID,
                "invalid-token"));

        verifyNoInteractions(idempotencyRepository);

        verify(schedules, never()).saveAndFlush(any(MaintenanceSchedule.class));
    }

    @Test
    void createsScheduleAndPreventsDuplicateCreation() throws Exception {

        var dto = createDTO();

        String hash = hashes.generateScheduleHash(dto);

        prepareIdempotency(BookingIdempotencyService.CREATE_SCHEDULE, hash);

        String confirmationToken = token(BookingIdempotencyService.CREATE_SCHEDULE, WORK_ORDER_ID, hash);

        var first = service.createScheduleForScope(dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                confirmationToken);

        var second = service.createScheduleForScope(dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                confirmationToken);

        assertEquals(201, first.status());
        assertEquals(first.status(), second.status());
        assertEquals(first.body(), second.body());

        ArgumentCaptor<MaintenanceSchedule> captor = ArgumentCaptor.forClass(MaintenanceSchedule.class);

        verify(schedules, times(1)).saveAndFlush(captor.capture());

        var created = captor.getValue();

        assertEquals(MaintenanceScheduleStatus.CONFIRMED, created.getStatus());

        assertEquals(WORK_ORDER_ID, created.getWorkOrderId());

        assertEquals(dto.getStartAt(), created.getStartAt());
        assertEquals(dto.getEndAt(), created.getEndAt());
    }

    @Test
    void rejectsCancelWithoutConfirmation() {

        assertDenied(
                () -> service.cancelScheduleForScope(SCHEDULE_ID, cancelDTO(), BEARER, REQUEST_KEY, ORGANIZATION_ID,
                        COMPLEX_ID, ""));

        assertEquals(MaintenanceScheduleStatus.CONFIRMED, schedule.getStatus());

        verifyNoInteractions(idempotencyRepository);

        verify(schedules, never()).flush();
    }

    @Test
    void rejectsCancelWithModifiedReason() throws Exception {

        var dto = cancelDTO();

        String confirmationToken = token(BookingIdempotencyService.CANCEL_SCHEDULE, SCHEDULE_ID,
                hashes.generateCancelHash(SCHEDULE_ID, dto.getReason()));

        dto.setReason("승인과 다른 취소 사유");

        assertDenied(
                () -> service.cancelScheduleForScope(SCHEDULE_ID, dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                        confirmationToken));

        assertEquals(MaintenanceScheduleStatus.CONFIRMED, schedule.getStatus());

        verifyNoInteractions(idempotencyRepository);
    }

    @Test
    void rejectsCancelOutsideComplex() {

        assertDenied(
                () -> service.cancelScheduleForScope(SCHEDULE_ID, cancelDTO(), BEARER, REQUEST_KEY, ORGANIZATION_ID,
                        999L, "invalid-token"));

        assertEquals(MaintenanceScheduleStatus.CONFIRMED, schedule.getStatus());

        verifyNoInteractions(idempotencyRepository);
    }

    @Test
    void cancelsScheduleAndPreventsDuplicateCancellation() throws Exception {

        var dto = cancelDTO();

        String hash = hashes.generateCancelHash(SCHEDULE_ID, dto.getReason());

        prepareIdempotency(BookingIdempotencyService.CANCEL_SCHEDULE, hash);

        String confirmationToken = token(BookingIdempotencyService.CANCEL_SCHEDULE, SCHEDULE_ID, hash);

        var first = service.cancelScheduleForScope(SCHEDULE_ID, dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                confirmationToken);

        var second = service.cancelScheduleForScope(SCHEDULE_ID, dto, BEARER, REQUEST_KEY, ORGANIZATION_ID, COMPLEX_ID,
                confirmationToken);

        assertEquals(200, first.status());
        assertEquals(first.status(), second.status());
        assertEquals(first.body(), second.body());

        assertEquals(MaintenanceScheduleStatus.CANCELLED, schedule.getStatus());

        assertEquals(ACTOR_ID, schedule.getCancelledBy());

        assertEquals("일정 변경", schedule.getCancellationReason());

        verify(schedules, times(1)).flush();
    }
}