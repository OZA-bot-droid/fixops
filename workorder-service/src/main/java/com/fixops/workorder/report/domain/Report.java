package com.fixops.workorder.report.domain;


import com.fixops.workorder.common.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "report")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Report extends BaseEntity {

    // 신고 ID
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 조직 ID
    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    // 신고 제목
    @Column(name = "title", nullable = false, length = 200)
    private String title;

    // 건물(단지) ID
    @Column(name = "complex_id")
    private Long complexId;

    // 장소 ID
    @Column(name = "location_id", nullable = false)
    private Long locationId;

    // 공용설비 신고 대상 (Asset 서비스의 논리 참조)
    @Column(name = "asset_id")
    private Long assetId;

    @Column(name = "reported_asset_name", length = 200)
    private String assetName;

    @Column(name = "reported_location_name", length = 200)
    private String assetLocationName;

    public void bindReportedAsset(Long assetId, String assetName, String locationName) {
        this.assetId = assetId;
        this.assetName = assetName;
        this.assetLocationName = locationName;
    }

    // 신고 내용
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    // 신고자 ID
    @Column(name = "reported_by", nullable = false)
    private Long reportedBy;

    @Column(name = "reporter_occupancy_version")
    private Long reporterOccupancyVersion;

    @Column(name = "reporter_home_location_id")
    private Long reporterHomeLocationId;

    public void bindOccupancy(Long version,Long homeLocationId) {
        if((version==null)!=(homeLocationId==null)
            ||(version!=null&&(version<=0||homeLocationId<=0)))
            throw new IllegalArgumentException("Invalid reporter occupancy scope");
        this.reporterOccupancyVersion=version;
        this.reporterHomeLocationId=homeLocationId;
    }

    // 신고 처리 상태
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReportStatus status = ReportStatus.REPORTED;

    // 신고를 검토한 관리자 또는 기술자 ID
    @Column(name = "reviewed_by")
    private Long reviewedBy;

    // 신고 검토 일시
    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    // 거절 사유
    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    // 작업지시로 전환되었을 때 생성된 WorkOrder ID
    @Column(name = "work_order_id")
    private Long workOrderId;


    // 신고 상태 변경
    public void changeStatus(ReportStatus newStatus) {
        this.status = newStatus;
    }

    // 신고 수정
    public void updateReport(Long locationId, String title, String description) {
        this.locationId = locationId;
        this.title = title.trim();
        this.description = description;
    }

    // 신고와 작업지시 연결
    public void linkWorkOrder(Long workOrderId) {
        this.workOrderId = workOrderId;
    }

    // 신고 검토
    public void review(Long reviewerId) {

        this.reviewedBy = reviewerId;
        this.reviewedAt = Instant.now();
    }
    // 신고 반려
    public void reject(Long adminId, String reason) {
        this.reviewedBy = adminId;
        this.reviewedAt = Instant.now();
        this.rejectionReason = reason;
        this.status = ReportStatus.REJECTED;
    }
}
