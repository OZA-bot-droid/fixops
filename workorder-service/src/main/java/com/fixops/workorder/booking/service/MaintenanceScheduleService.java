package com.fixops.workorder.booking.service;

import com.fixops.workorder.booking.domain.BookingIdempotency;
import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.domain.MaintenanceScheduleStatus;
import com.fixops.workorder.booking.domain.ScheduleProposal;
import com.fixops.workorder.booking.domain.ScheduleProposalStatus;
import com.fixops.workorder.booking.dto.ScheduleResponseDTO;
import com.fixops.workorder.booking.dto.ScheduleSaveDTO;
import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.booking.policy.BookingDeadlinePolicy;
import com.fixops.workorder.booking.repository.MaintenanceScheduleRepository;
import com.fixops.workorder.booking.repository.ScheduleProposalRepository;
import com.fixops.workorder.booking.util.BookingRequestHashGenerator;
import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.booking.dto.ScheduleCancelDTO;
import com.fixops.workorder.grpc.security.BookingConfirmationVerifier;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Transactional
public class MaintenanceScheduleService {

    private final MaintenanceScheduleRepository scheduleRepository;

    private final ScheduleProposalRepository proposalRepository;

    private final WorkOrderRepository workOrderRepository;

    private final BookingIdempotencyService idempotencyService;

    private final BookingLockService bookingLockService;

    private final BookingRequestHashGenerator hashGenerator;

    private final BookingDeadlinePolicy deadlinePolicy;

    private final BookingAccessPolicy accessPolicy;

    private final JsonMapper jsonMapper;

    private final Clock clock;

    private final BookingConfirmationVerifier confirmationVerifier;


    // 기존 REST 방문 예약 등록
    public BookingIdempotencyService.StoredResponse createSchedule(ScheduleSaveDTO dto, String bearer,
                                                                   String requestKey) {

        return createScheduleInternal(dto, bearer, requestKey, null, null, null, false);
    }


    // gRPC 방문 예약 등록
    public BookingIdempotencyService.StoredResponse createScheduleForScope(ScheduleSaveDTO dto, String bearer,
                                                                           String requestKey, Long organizationId,
                                                                           Long complexId, String confirmationToken) {

        // 1. 인증 범위 검증
        if (organizationId == null || organizationId <= 0 || (complexId != null && complexId <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 사용자 최종 확인 증표 필수
        if (confirmationToken == null || confirmationToken.isBlank()) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 3. 기존 등록 로직 호출
        return createScheduleInternal(dto, bearer, requestKey, organizationId, complexId, confirmationToken, true);
    }


    // 공통 방문 예약 등록 로직
    private BookingIdempotencyService.StoredResponse createScheduleInternal(ScheduleSaveDTO dto, String bearer,
                                                                            String requestKey, Long organizationId,
                                                                            Long complexId, String confirmationToken,
                                                                            boolean enforceScope) {

        // 1. 기본 입력값 검증
        validateCreateInput(dto);

        idempotencyService.validateRequestKey(requestKey);


        // 2. WorkOrder 잠금 조회
        WorkOrder workOrder = workOrderRepository.findByIdForUpdate(dto.getWorkOrderId()).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));


        // 3. gRPC 조직 및 단지 인증 범위 검증
        if (enforceScope) {
            if (!Objects.equals(organizationId, workOrder.getOrganizationId()) || !Objects.equals(complexId,
                                                                                                  workOrder.getComplexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
        }


        // 4. 기존 Member 인증·인가 및 예약 요청 권한 검증
        Long userId = accessPolicy.requireCreateSchedule(bearer, workOrder);


        // 5. 요청 해시 계산
        String requestHash = hashGenerator.generateScheduleHash(dto);


        // 6. gRPC 사용자 최종 확인 증표 검증
        if (enforceScope) {

            confirmationVerifier.verify(confirmationToken, BookingIdempotencyService.CREATE_SCHEDULE, userId,
                                        workOrder.getOrganizationId(), workOrder.getComplexId(), workOrder.getId(),
                                        requestKey, requestHash, clock.instant());
        }


        // 7. 멱등성 요청 키 등록
        BookingIdempotencyService.ClaimResult claim = idempotencyService.claim(workOrder.getId(),
                                                                               workOrder.getOrganizationId(), userId,
                                                                               BookingIdempotencyService.CREATE_SCHEDULE,
                                                                               requestKey, requestHash,
                                                                               clock.instant());

        BookingIdempotency idempotency = claim.idempotency();


        // 8. 기존 요청이면 최초 응답 반환
        if (!claim.newlyCreated()) {

            return new BookingIdempotencyService.StoredResponse(idempotency.getResponseStatus(),
                                                                idempotency.getResponseBody());
        }


        // 9. 잠금 및 요청 키 처리 이후 기준 시각 결정
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);


        // 10. WorkOrder 예약 가능 상태 검증
        validateBookableWorkOrder(workOrder);


        // 11. 담당 기술자 확인
        Long technicianId = workOrder.getAssignedTo();


        // 12. 서버에 저장된 예상 방문 소요시간 조회
        Integer durationMinutes = workOrder.getEstimatedDurationMinutes();

        if (durationMinutes == null) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }


        // 13. 실제 예약 종료 시각 계산
        Instant expectedEndAt = dto.getStartAt().plus(durationMinutes, ChronoUnit.MINUTES);


        // 요청 종료 시각과 서버 계산 결과 비교
        if (!expectedEndAt.equals(dto.getEndAt())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 14. 방문 시간 정책 검증
        deadlinePolicy.validateProposedTime(dto.getStartAt(), expectedEndAt, now);


        // 15. 동일 WorkOrder 활성 예약 확인
        validateNoActiveSchedule(workOrder.getId());


        // 16. 기술자 점유 시간 충돌 검사
        validateNoTimeConflict(technicianId, dto.getStartAt(), dto.getEndAt());


        // 17. 즉시 확정 예약 생성
        MaintenanceSchedule schedule = MaintenanceSchedule.builder().workOrderId(workOrder.getId()).technicianId(
                technicianId).requestedBy(userId).startAt(dto.getStartAt()).endAt(expectedEndAt).status(
                MaintenanceScheduleStatus.CONFIRMED).confirmedAt(now).negotiationExpiresAt(null).currentProposalId(
                null).requestReason(hashGenerator.normalizeReason(dto.getReason())).build();


        // 18. 예약 저장 및 DB 제약조건 검증
        scheduleRepository.saveAndFlush(schedule);


        // 19. 응답 DTO 생성
        ScheduleResponseDTO responseDTO = ScheduleResponseDTO.fromEntity(schedule);


        // 20. 공통 API 응답 생성
        ApiResponse<ScheduleResponseDTO> response = ApiResponse.success(responseDTO);


        // 21. JSON 응답 생성
        String responseBody = jsonMapper.writeValueAsString(response);

        int responseStatus = HttpStatus.CREATED.value();


        // 22. 최초 응답 저장
        idempotencyService.saveResponse(idempotency, responseStatus, responseBody);


        // 23. 응답 반환
        return new BookingIdempotencyService.StoredResponse(responseStatus, responseBody);
    }


    // =====================================
    // 기존 REST 방문 예약 취소
    // =====================================
    public BookingIdempotencyService.StoredResponse cancelSchedule(Long scheduleId, ScheduleCancelDTO dto, String bearer, String requestKey) {

        return cancelScheduleInternal(
                scheduleId,
                dto,
                bearer,
                requestKey,
                null,
                null,
                null,
                false
        );
    }


    // =====================================
    // gRPC 인증 범위 기반 방문 예약 취소
    // =====================================
    public BookingIdempotencyService.StoredResponse cancelScheduleForScope(Long scheduleId, ScheduleCancelDTO dto,
                                                                           String bearer, String requestKey,
                                                                           Long organizationId, Long complexId,
                                                                           String confirmationToken) {

        // 1. 인증 범위 검증
        if (organizationId == null || organizationId <= 0 || (complexId != null && complexId <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 사용자 최종 확인 증표 필수
        if (confirmationToken == null || confirmationToken.isBlank()) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        // 3. 증표 길이 제한
        if (confirmationToken.length() > 4096) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 4. 공통 취소 서비스 호출
        return cancelScheduleInternal(scheduleId, dto, bearer, requestKey, organizationId, complexId, confirmationToken,
                true);
    }

    // =====================================
    // 공통 방문 예약 취소
    // =====================================
    private BookingIdempotencyService.StoredResponse cancelScheduleInternal(Long scheduleId, ScheduleCancelDTO dto,
                                                                            String bearer, String requestKey,
                                                                            Long organizationId, Long complexId,
                                                                            String confirmationToken,
                                                                            boolean enforceScope) {

        // 1. 기본 입력값 검증
        validateScheduleActionInput(scheduleId, requestKey);

        if (dto == null || dto.getReason() == null || dto.getReason().isBlank() || dto.getReason().length() > 1000) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 2. 취소 사유 정규화
        String reason = hashGenerator.normalizeReason(dto.getReason());

        // 3. WorkOrder 및 MaintenanceSchedule 잠금
        BookingLockService.LockedSchedule locked = bookingLockService.lockSchedule(scheduleId);

        WorkOrder workOrder = locked.workOrder();

        MaintenanceSchedule schedule = locked.schedule();

        // 4. gRPC 조직 및 단지 범위 검증
        if (enforceScope) {

            if (!Objects.equals(organizationId, workOrder.getOrganizationId()) || !Objects.equals(complexId,
                    workOrder.getComplexId())) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }
        }

        // 5. 기존 Member 권한 및 예약 취소 권한 검증
        Long userId = accessPolicy.requireCancelSchedule(bearer, workOrder, schedule);

        // 6. 기존 취소 요청 Hash 생성
        String requestHash = hashGenerator.generateCancelHash(scheduleId, reason);

        // 7. gRPC 사용자 최종 확인 증표 검증
        if (enforceScope) {

            confirmationVerifier.verify(
                    confirmationToken,
                    BookingIdempotencyService.CANCEL_SCHEDULE,
                    userId,
                    workOrder.getOrganizationId(),
                    workOrder.getComplexId(),
                    scheduleId,
                    requestKey,
                    requestHash,
                    clock.instant()
            );
        }

        // 8. 기존 멱등성 요청 확인
        BookingIdempotencyService.ClaimResult claim = idempotencyService.claim(workOrder.getId(),
                workOrder.getOrganizationId(), userId, BookingIdempotencyService.CANCEL_SCHEDULE, requestKey,
                requestHash, clock.instant());

        // 9. 기존 성공 요청 응답 반환
        if (!claim.newlyCreated()) {

            return replayScheduleResponse(claim.idempotency());
        }

        // 10. 취소 가능한 예약 상태 검증
        if (!schedule.getStatus().isActive()) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }

        // 11. 현재 Proposal 잠금
        ScheduleProposal proposal = schedule.getCurrentProposalId() == null ? null : bookingLockService.lockCurrentProposal(
                schedule, schedule.getCurrentProposalId());

        // 12. 기준 시각 결정
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        // 13. 기존 일정 협의 상태 처리 유지
        if (schedule.getStatus().isNegotiating()) {

            if (proposal == null || !proposal.getStatus().isPending()) {

                throw new IllegalStateException("협의 중인 예약의 현재 Proposal 상태가 올바르지 않습니다.");
            }

            // 만료된 협의 상태 검증
            schedule.validateNegotiationDeadline(now);

            if (proposal.isExpired(now)) {

                throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
            }

            // 기존 Proposal 취소 처리
            proposal.cancel(userId, reason, now);
        } else {

            // 이전 협의 방식으로 생성된 예약의 정합성 유지
            if (proposal != null && proposal.getStatus() != ScheduleProposalStatus.ACCEPTED) {

                throw new IllegalStateException("확정 예약의 현재 Proposal 상태가 올바르지 않습니다.");
            }
        }

        // 14. MaintenanceSchedule 취소
        schedule.cancel(userId, reason, now);

        // 15. 변경사항 및 최초 응답 저장
        return saveScheduleActionResponse(claim.idempotency(), schedule, proposal);
    }

//    // 방문 완료
//    public BookingIdempotencyService.StoredResponse completeSchedule(Long scheduleId, String bearer,
//                                                                     String requestKey) {
//
//        // 1. 기본 입력값 검증
//        validateScheduleActionInput(scheduleId, requestKey);
//
//
//        // 2. WorkOrder 및 MaintenanceSchedule 잠금
//        BookingLockService.LockedSchedule locked = bookingLockService.lockSchedule(scheduleId);
//
//
//        WorkOrder workOrder = locked.workOrder();
//
//        MaintenanceSchedule schedule = locked.schedule();
//
//
//        // 3. Member TECHNICIAN 역할 및 배정 관계 검증
//        Long userId = accessPolicy.requireCompleteSchedule(bearer, workOrder, schedule);
//
//        // 4. 요청 Hash 생성
//        String requestHash = hashGenerator.generateCompleteHash(scheduleId);
//
//
//        // 5. 멱등성 요청 확인
//        BookingIdempotencyService.ClaimResult claim = idempotencyService.claim(workOrder.getId(),
//                                                                               workOrder.getOrganizationId(), userId,
//                                                                               BookingIdempotencyService.COMPLETE_SCHEDULE,
//                                                                               requestKey, requestHash,
//                                                                               clock.instant());
//
//
//        // 6. 기존 성공 요청 응답 반환
//        if (!claim.newlyCreated()) {
//
//            return replayScheduleResponse(claim.idempotency());
//        }
//
//
//        // 7. 확정 예약 여부 확인
//        if (schedule.getStatus() != MaintenanceScheduleStatus.CONFIRMED) {
//
//            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
//        }
//
//
//        // 8. WorkOrder 상태 및 기술자 확인
//        validateBookableWorkOrder(workOrder);
//
//
//        // 9. 현재 Proposal 잠금
//        ScheduleProposal proposal = schedule.getCurrentProposalId() == null ? null : bookingLockService.lockCurrentProposal(
//                schedule, schedule.getCurrentProposalId());
//
//
//        // 이전 협의 방식으로 생성된 확정 예약만 검증
//        if (proposal != null && proposal.getStatus() != ScheduleProposalStatus.ACCEPTED) {
//
//            throw new IllegalStateException("확정 예약의 Proposal 상태가 올바르지 않습니다.");
//        }
//
//
//        // 10. 기준 시각 결정
//        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
//
//
//        // 11. 방문 완료
//        schedule.complete(userId, now);
//
//
//        // 12. 변경사항 및 응답 저장
//        return saveScheduleActionResponse(claim.idempotency(), schedule, proposal);
//    }

    // 독립적인 방문 완료 요청 제한
    public BookingIdempotencyService.StoredResponse completeSchedule(Long scheduleId, String bearer,
                                                                     String requestKey) {

        // 1. 기본 입력값 검증
        validateScheduleActionInput(scheduleId, requestKey);

        // 2. WorkOrder 및 MaintenanceSchedule 잠금
        BookingLockService.LockedSchedule locked = bookingLockService.lockSchedule(scheduleId);

        WorkOrder workOrder = locked.workOrder();

        MaintenanceSchedule schedule = locked.schedule();

        // 3. 기술자 권한 및 배정 관계 검증
        Long userId = accessPolicy.requireCompleteSchedule(bearer, workOrder, schedule);

        // 4. 기존 요청 Hash 생성
        String requestHash = hashGenerator.generateCompleteHash(scheduleId);

        // 5. 멱등성 확인
        BookingIdempotencyService.ClaimResult claim = idempotencyService.claim(workOrder.getId(),
                                                                               workOrder.getOrganizationId(), userId,
                                                                               BookingIdempotencyService.COMPLETE_SCHEDULE,
                                                                               requestKey, requestHash,
                                                                               clock.instant());

        // 6. 기존 성공 요청은 동일 응답 반환
        if (!claim.newlyCreated()) {

            return replayScheduleResponse(claim.idempotency());
        }

        // 7. 신규 독립 방문 완료 요청 제한
        // 작업지시 완료 시 방문 예약도 자동 완료됨
        throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
    }

    // 최초 예약 요청 입력값 검증
    private void validateCreateInput(ScheduleSaveDTO dto) {

        if (dto == null || dto.getWorkOrderId() == null || dto.getWorkOrderId() <= 0 || dto.getStartAt() == null || dto.getEndAt() == null || !dto.getStartAt().isBefore(
                dto.getEndAt())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        if (dto.getReason() != null && dto.getReason().length() > 1000) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // PostgreSQL TIMESTAMPTZ 정밀도와 일치하도록 제한
        if (dto.getStartAt().getNano() % 1000 != 0 || dto.getEndAt().getNano() % 1000 != 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // WorkOrder 예약 가능 상태 검증
    private void validateBookableWorkOrder(WorkOrder workOrder) {

        WorkOrderStatus status = workOrder.getStatus();


        if (status != WorkOrderStatus.ASSIGNED && status != WorkOrderStatus.IN_PROGRESS) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }


        if (workOrder.getAssignedTo() == null || workOrder.getAssignedTo() <= 0) {

            throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION);
        }
    }

    // 동일 WorkOrder 활성 예약 검증
    private void validateNoActiveSchedule(Long workOrderId) {

        boolean exists = scheduleRepository.existsByWorkOrderIdAndStatusIn(workOrderId,
                                                                           MaintenanceScheduleStatus.activeStatuses());


        if (exists) {

            throw new BusinessException(ErrorCode.BOOKING_CONFLICT);
        }
    }

    // 기술자 점유 시간 충돌 검증
    private void validateNoTimeConflict(Long technicianId, Instant startAt, Instant endAt) {

        boolean overlaps = scheduleRepository.existsOverlappingSchedule(technicianId,
                                                                        MaintenanceScheduleStatus.occupyingStatuses(),
                                                                        startAt, endAt);


        if (overlaps) {

            throw new BusinessException(ErrorCode.BOOKING_CONFLICT);
        }
    }

    // 예약 상태 변경 요청 기본 검증
    private void validateScheduleActionInput(Long scheduleId, String requestKey) {

        if (scheduleId == null || scheduleId <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        idempotencyService.validateRequestKey(requestKey);

    }


    // 최초 상태 변경 응답 저장
    private BookingIdempotencyService.StoredResponse saveScheduleActionResponse(BookingIdempotency idempotency,
                                                                                MaintenanceSchedule schedule,
                                                                                ScheduleProposal proposal) {

        // 상태 변경 및 DB 제약조건 확인
        scheduleRepository.flush();


        ScheduleResponseDTO responseDTO = ScheduleResponseDTO.fromEntity(schedule, proposal);


        ApiResponse<ScheduleResponseDTO> response = ApiResponse.success(responseDTO);


        String responseBody = jsonMapper.writeValueAsString(response);


        int responseStatus = HttpStatus.OK.value();


        idempotencyService.saveResponse(idempotency, responseStatus, responseBody);


        return new BookingIdempotencyService.StoredResponse(responseStatus, responseBody);
    }


    // 기존 성공 응답 반환
    private BookingIdempotencyService.StoredResponse replayScheduleResponse(BookingIdempotency idempotency) {

        return new BookingIdempotencyService.StoredResponse(idempotency.getResponseStatus(),
                                                            idempotency.getResponseBody());
    }
}