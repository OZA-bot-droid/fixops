package com.fixops.workorder.booking.controller;

import com.fixops.workorder.booking.dto.*;
import com.fixops.workorder.booking.service.AvailabilityService;
import com.fixops.workorder.booking.service.BookingIdempotencyService;
import com.fixops.workorder.booking.service.MaintenanceScheduleService;
import com.fixops.workorder.booking.service.ScheduleQueryService;
import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.booking.holiday.dto.ClosedDaysResponseDTO;
import com.fixops.workorder.booking.holiday.service.HolidayCalendarService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/schedules")
@RequiredArgsConstructor
public class MaintenanceScheduleController {

    private final MaintenanceScheduleService scheduleService;
    private final ScheduleQueryService scheduleQueryService;
    private final AvailabilityService availabilityService;
    private final HolidayCalendarService holidayCalendarService;

    // 최초 방문 예약 요청
    @PostMapping
    public ResponseEntity<String> createSchedule(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                 @RequestHeader("Idempotency-Key") String requestKey,
                                                 @Valid @RequestBody ScheduleSaveDTO dto) {

        BookingIdempotencyService.StoredResponse response = scheduleService.createSchedule(dto, bearer, requestKey);

        return ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON).body(response.body());
    }


    // 예약 취소
    @PostMapping("/{scheduleId}/cancel")
    public ResponseEntity<String> cancelSchedule(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                 @RequestHeader("Idempotency-Key") String requestKey,
                                                 @PathVariable Long scheduleId,
                                                 @Valid @RequestBody ScheduleCancelDTO dto) {

        BookingIdempotencyService.StoredResponse response = scheduleService.cancelSchedule(scheduleId, dto, bearer, requestKey);


        return ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON).body(response.body());
    }

    // 방문 완료
    @PostMapping("/{scheduleId}/complete")
    public ResponseEntity<String> completeSchedule(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                   @RequestHeader("Idempotency-Key") String requestKey,
                                                   @PathVariable Long scheduleId) {

        BookingIdempotencyService.StoredResponse response = scheduleService.completeSchedule(scheduleId, bearer, requestKey);

        return ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON).body(response.body());
    }


    // 관리자 예약 목록 조회
    @GetMapping
    public ResponseEntity<ApiResponse<Page<ScheduleReadDTO>>> getSchedules(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                                           @ModelAttribute ScheduleSearchDTO dto) {

        Page<ScheduleReadDTO> response = scheduleQueryService.getSchedules(dto, bearer);

        return ResponseEntity.ok(ApiResponse.success(response));
    }


    // 기술자 본인의 예약 목록 조회
    @GetMapping("/my")
    public ResponseEntity<ApiResponse<Page<ScheduleReadDTO>>> getMySchedules(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                                             @ModelAttribute ScheduleSearchDTO dto) {

        Page<ScheduleReadDTO> response = scheduleQueryService.getMySchedules(dto, bearer);


        return ResponseEntity.ok(ApiResponse.success(response));
    }


    // 예약 요청자 본인의 예약 목록 조회
    @GetMapping("/requested-by-me")
    public ResponseEntity<ApiResponse<Page<ScheduleReadDTO>>> getRequestedSchedules(
            @RequestHeader(value = "Authorization", required = false) String bearer, @ModelAttribute ScheduleSearchDTO dto) {

        Page<ScheduleReadDTO> response = scheduleQueryService.getRequestedSchedules(dto, bearer);


        return ResponseEntity.ok(ApiResponse.success(response));
    }


    // 예약 상세 조회
    @GetMapping("/{scheduleId}")
    public ResponseEntity<ApiResponse<ScheduleReadDTO>> getSchedule(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                                    @PathVariable Long scheduleId) {

        ScheduleReadDTO response = scheduleQueryService.getSchedule(scheduleId, bearer);


        return ResponseEntity.ok(ApiResponse.success(response));
    }

    // =====================================
    // 방문 예약 가능 시간 조회
    // =====================================

    @GetMapping("/available")
    public ResponseEntity<ApiResponse<AvailabilityResponseDTO>> getAvailableSlots(
            @RequestHeader(value = "Authorization", required = false) String bearer, @RequestParam Long workOrderId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "60") int durationMinutes) {

        AvailabilityResponseDTO response = availabilityService.getAvailableSlots(workOrderId, date, durationMinutes, bearer);


        return ResponseEntity.ok(ApiResponse.success(response));
    }


    // 월별 예약 제한 날짜 조회
    @GetMapping("/calendar/closed-days")
    public ResponseEntity<ApiResponse<ClosedDaysResponseDTO>> getClosedDays(@RequestHeader(value = "Authorization", required = false) String bearer,
                                                                            @RequestParam Long organizationId,
                                                                            @RequestParam(required = false) Long complexId,
                                                                            @RequestParam(required = false) Long locationId,
                                                                            @RequestParam int year,
                                                                            @RequestParam int month) {

        ClosedDaysResponseDTO response = holidayCalendarService.getClosedDays(year, month, organizationId, complexId, locationId, bearer);

        return ResponseEntity.ok(ApiResponse.success(response));
    }
}
