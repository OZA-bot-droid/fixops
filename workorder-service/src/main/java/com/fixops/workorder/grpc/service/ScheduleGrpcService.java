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


    // =====================================
    // gRPC 예약 가능 시간 후보 조회
    // =====================================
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

                AvailableSlot availableSlot = AvailableSlot.newBuilder()

                        // 기존 slotId의 기술자 ID 비노출
                        .setSlotId(UUID.randomUUID().toString())

                        .setStartAt(slot.startAt().toString())

                        .setEndAt(slot.endAt().toString())

                        .build();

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
}