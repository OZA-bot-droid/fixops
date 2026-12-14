package com.fixops.workorder.report.dto;

import com.fixops.workorder.report.domain.Report;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReportSaveDTO {
    // 조직 ID
    @NotNull(message = "조직 ID는 필수입니다.")
    @Positive(message = "조직 ID는 양수여야 합니다.")
    private Long organizationId;

    // 건물(단지) ID
    @Positive(message = "단지 ID는 양수여야 합니다.")
    private Long complexId;

    // 장소 ID
    @NotNull(message = "장소는 필수입니다.")
    @Positive(message = "장소 ID는 양수여야 합니다.")
    private Long locationId;

    // 신고 제목
    @NotBlank(message = "신고 제목은 필수입니다.")
    @Size(max = 200, message = "신고 제목은 200자 이하여야 합니다.")
    private String title;

    // 신고 내용
    private String description;

    // 공용설비 신고 시 필수, 기존 세대 신고에는 null
    @Positive
    private Long assetId;

    public ReportSaveDTO(Long organizationId, Long complexId, Long locationId, String title, String description) {
        this(organizationId, complexId, locationId, title, description, null);
    }

    public Report toEntity(Long reportedBy) {
        return Report.builder()
                .organizationId(this.organizationId)
                .complexId(this.complexId)
                .locationId(this.locationId)
                .title(this.title.trim())
                .description(this.description)
                .reportedBy(reportedBy)
                .build();
    }
}
