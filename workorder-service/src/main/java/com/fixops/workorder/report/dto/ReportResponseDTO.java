package com.fixops.workorder.report.dto;


import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import com.fixops.workorder.booking.domain.ReportBookingState;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReportResponseDTO {

    private Long id;

    // 조직 id
    private Long organizationId;

    // 건물(단지) ID
    private Long complexId;

    // 장소 ID
    private Long locationId;

    // 공용설비 및 신고 당시의 표시 이름
    private Long assetId;
    private String assetName;
    private String locationName;

    // 제목
    private String title;

    // 상세 내용
    private String description;

    // 신고자(user) id
    private Long reportedBy;

    // 신고자 이름
    private String reportedByName;

    // 신고 상태
    private ReportStatus status;

    // 화면 표시용 방문 예약 상태
    private ReportBookingState bookingState;

    // 연동된 작업지시 id
    private Long workOrderId;

    // 연동된 작업지시 제목
    private String workOrderTitle;

    // 신고를 검토한 관리자 ID
    private Long reviewedBy;

    // 신고 검토자 이름
    private String reviewedByName;

    // 관리자 검토 일시
    private Instant reviewedAt;

    // 거절 사유
    private String rejectionReason;

    private Instant createdAt;
    private Instant updatedAt;

    // 기존 호출 방식 유지
    public static ReportResponseDTO fromEntity(Report report) {

        return fromEntity(report, null);
    }


    // 기존 작업지시 제목을 포함한 호출 방식 유지
    public static ReportResponseDTO fromEntity(Report report, String workOrderTitle) {

        return fromEntity(report, workOrderTitle, null);
    }


    // 기존 방문 예약 상태를 포함한 호출 방식 유지
    public static ReportResponseDTO fromEntity(Report report, String workOrderTitle, ReportBookingState bookingState) {

        return fromEntity(report, workOrderTitle, bookingState, null, null);
    }


    // 회원 이름을 포함한 DTO 반환
    public static ReportResponseDTO fromEntity(Report report, String workOrderTitle, ReportBookingState bookingState,
                                               String reportedByName, String reviewedByName) {

        return ReportResponseDTO.builder()
                .id(report.getId())
                .organizationId(report.getOrganizationId())
                .complexId(report.getComplexId())
                .locationId(report.getLocationId())
                .assetId(report.getAssetId())
                .assetName(report.getAssetName())
                .locationName(report.getAssetLocationName())
                .title(report.getTitle())
                .description(report.getDescription())
                .reportedBy(report.getReportedBy())
                .reportedByName(reportedByName)
                .status(report.getStatus())
                .bookingState(bookingState)
                .workOrderId(report.getWorkOrderId())
                .workOrderTitle(workOrderTitle)
                .reviewedBy(report.getReviewedBy())
                .reviewedByName(reviewedByName)
                .reviewedAt(report.getReviewedAt())
                .rejectionReason(report.getRejectionReason())
                .createdAt(report.getCreatedAt())
                .updatedAt(report.getUpdatedAt())
                .build();
    }
}