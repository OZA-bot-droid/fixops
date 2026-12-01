package com.fixops.workorder.booking.controller;

import com.fixops.workorder.booking.dto.ScheduleProposalRejectDTO;
import com.fixops.workorder.booking.dto.ScheduleProposalSaveDTO;
import com.fixops.workorder.booking.service.BookingIdempotencyService;
import com.fixops.workorder.booking.service.ScheduleProposalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.fixops.workorder.booking.dto.ScheduleProposalResponseDTO;
import com.fixops.workorder.booking.service.ScheduleQueryService;
import com.fixops.workorder.common.response.ApiResponse;

import java.util.List;


@RestController
@RequestMapping("/schedules/{scheduleId}/proposals")
@RequiredArgsConstructor
public class ScheduleProposalController {

    private final ScheduleProposalService proposalService;
    private final ScheduleQueryService scheduleQueryService;

    // 1. 대체 시간 제안 및 재제안
    @PostMapping
    public ResponseEntity<String> createProposal(@RequestHeader(value = "Authorization", required = false) String bearer, @RequestHeader("Idempotency-Key") String requestKey,
                                                 @PathVariable Long scheduleId, @Valid @RequestBody ScheduleProposalSaveDTO dto) {

        BookingIdempotencyService.StoredResponse response = proposalService.createProposal(scheduleId, dto, bearer, requestKey);

        return toResponseEntity(response);
    }


    // 2. 현재 시간 제안 수락
    @PostMapping("/{proposalId}/accept")
    public ResponseEntity<String> acceptProposal(@RequestHeader(value = "Authorization", required = false) String bearer, @RequestHeader("Idempotency-Key") String requestKey,
                                                 @PathVariable Long scheduleId, @PathVariable Long proposalId) {

        BookingIdempotencyService.StoredResponse response = proposalService.acceptProposal(scheduleId, proposalId, bearer, requestKey);

        return toResponseEntity(response);
    }


    // 3. 현재 시간 제안 거절
    @PostMapping("/{proposalId}/reject")
    public ResponseEntity<String> rejectProposal(@RequestHeader(value = "Authorization", required = false) String bearer, @RequestHeader("Idempotency-Key") String requestKey,
                                                 @PathVariable Long scheduleId, @PathVariable Long proposalId, @Valid @RequestBody ScheduleProposalRejectDTO dto) {

        BookingIdempotencyService.StoredResponse response = proposalService.rejectProposal(scheduleId, proposalId, dto, bearer, requestKey);

        return toResponseEntity(response);
    }


    // 4. 공통 HTTP 응답 변환
    private ResponseEntity<String> toResponseEntity(BookingIdempotencyService.StoredResponse response) {

        return ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON).body(response.body());
    }

    // 전체 방문 일정 협의 이력 조회
    @GetMapping
    public ResponseEntity<ApiResponse<List<ScheduleProposalResponseDTO>>> getProposals(@RequestHeader(value = "Authorization", required = false) String bearer, @PathVariable Long scheduleId) {

        List<ScheduleProposalResponseDTO> response = scheduleQueryService.getProposals(scheduleId, bearer);

        return ResponseEntity.ok(ApiResponse.success(response));
    }
}