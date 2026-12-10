package com.fixops.workorder.photo.service;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.report.dto.ReportSaveDTO;
import com.fixops.workorder.report.dto.ReportUpdateDTO;
import com.fixops.workorder.report.dto.ReportResponseDTO;
import com.fixops.workorder.report.service.ReportService;
import com.fixops.workorder.workorder.dto.WorkOrderSaveDTO;
import com.fixops.workorder.workorder.dto.WorkOrderResponseDTO;
import com.fixops.workorder.workorder.service.WorkOrderService;

import jakarta.persistence.EntityManager;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional
public class PhotoService {

    private static final int MAX_COUNT = 3;

    private static final long MAX_SIZE = 5L * 1024 * 1024;

    private static final long MAX_PIXELS = 20_000_000L;

    private final JdbcTemplate jdbcTemplate;

    private final EntityManager entityManager;

    private final ReportService reportService;

    private final WorkOrderService workOrderService;

    private record ValidatedPhoto(String contentType, byte[] content) {
    }

    public record PhotoInfo(Long id, int position, String contentType, String source) {
    }

    public record PhotoContent(String contentType, byte[] content) {
    }

    // 신고 등록 및 사진 저장
    public ReportResponseDTO createReport(ReportSaveDTO dto, List<MultipartFile> images, String bearer) {
        List<ValidatedPhoto> photos = validateImages(images);

        ReportResponseDTO result = reportService.createReport(dto, bearer);

        entityManager.flush();

        savePhotos(result.getId(), null, photos);

        return result;
    }

    // 작업지시 등록 및 사진 저장
    public WorkOrderResponseDTO createWorkOrder(WorkOrderSaveDTO dto, List<MultipartFile> images, String bearer) {
        List<ValidatedPhoto> photos = validateImages(images);

        WorkOrderResponseDTO result = workOrderService.createWorkOrder(dto, bearer);

        entityManager.flush();

        savePhotos(null, result.getId(), photos);

        return result;
    }

    // 신고 수정 및 사진 교체
    public ReportResponseDTO updateReport(Long reportId, ReportUpdateDTO dto, List<MultipartFile> images,
                                          boolean replaceImages, String bearer) {
        List<ValidatedPhoto> photos = validateImages(images);

        if (!replaceImages && !photos.isEmpty()) {
            throw invalidInput();
        }

        // 기존 신고 수정 권한 및 상태 검증
        ReportResponseDTO result = reportService.updateReport(reportId, dto, bearer);

        if (replaceImages) {

            entityManager.flush();

            jdbcTemplate.update("""
                                        DELETE FROM workorder_photo
                                        WHERE report_id = ?
                                        """, reportId);

            savePhotos(reportId, null, photos);
        }

        return result;
    }

    // 실제 이미지 검증
    private List<ValidatedPhoto> validateImages(List<MultipartFile> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }

        if (images.size() > MAX_COUNT) {
            throw invalidInput();
        }

        List<ValidatedPhoto> result = new ArrayList<>();

        for (MultipartFile image : images) {

            if (image == null || image.isEmpty() || image.getSize() > MAX_SIZE) {

                throw invalidInput();
            }

            try {
                byte[] content = image.getBytes();

                try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {

                    if (input == null) {
                        throw invalidInput();
                    }

                    var readers = ImageIO.getImageReaders(input);

                    if (!readers.hasNext()) {
                        throw invalidInput();
                    }

                    ImageReader reader = readers.next();

                    try {
                        reader.setInput(input, true, true);

                        String format = reader.getFormatName().toLowerCase(Locale.ROOT);

                        String contentType = switch (format) {

                            case "jpeg", "jpg" -> "image/jpeg";

                            case "png" -> "image/png";

                            case "webp" -> "image/webp";

                            default -> throw invalidInput();
                        };

                        int width = reader.getWidth(0);

                        int height = reader.getHeight(0);

                        if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {

                            throw invalidInput();
                        }

                        // 손상된 이미지 확인
                        if (reader.read(0) == null) {
                            throw invalidInput();
                        }

                        result.add(new ValidatedPhoto(contentType, content));

                    } finally {
                        reader.dispose();
                    }
                }

            } catch (IOException | IllegalArgumentException e) {

                throw invalidInput();
            }
        }

        return result;
    }

    private void savePhotos(Long reportId, Long workOrderId, List<ValidatedPhoto> photos) {
        for (int i = 0; i < photos.size(); i++) {

            ValidatedPhoto photo = photos.get(i);

            jdbcTemplate.update("""
                                        INSERT INTO workorder_photo (
                                            report_id,
                                            work_order_id,
                                            position,
                                            content_type,
                                            content
                                        )
                                        VALUES (?, ?, ?, ?, ?)
                                        """, reportId, workOrderId, i + 1, photo.contentType(), photo.content());
        }
    }

    // 신고 상세 접근 권한 검증
    private void authorizeReport(Long reportId, boolean mine, String bearer) {
        if (mine) {

            reportService.getMyReportDetail(reportId, bearer);

        } else {

            reportService.getAdminReportDetail(reportId, bearer);
        }
    }

    // 신고 사진 목록
    @Transactional(readOnly = true)
    public List<PhotoInfo> getReportPhotos(Long reportId, boolean mine, String bearer) {
        authorizeReport(reportId, mine, bearer);

        return jdbcTemplate.query("""
                                          SELECT id, position, content_type
                                          FROM workorder_photo
                                          WHERE report_id = ?
                                          ORDER BY position
                                          """, (rs, rowNum) -> new PhotoInfo(rs.getLong("id"), rs.getInt("position"),
                                                                             rs.getString("content_type"), "REPORT"),
                                  reportId);
    }

    // 신고 사진 원본 조회
    @Transactional(readOnly = true)
    public PhotoContent getReportPhoto(Long reportId, Long photoId, boolean mine, String bearer) {
        authorizeReport(reportId, mine, bearer);

        return findPhoto("""
                                 SELECT content_type, content
                                 FROM workorder_photo
                                 WHERE report_id = ?
                                   AND id = ?
                                 """, reportId, photoId);
    }

    // 작업지시 사진 및 원본 신고 사진 목록
    @Transactional(readOnly = true)
    public List<PhotoInfo> getWorkOrderPhotos(Long workOrderId, String bearer) {
        workOrderService.getWorkOrder(workOrderId, bearer);

        return jdbcTemplate.query("""
                                          SELECT
                                              id,
                                              position,
                                              content_type,
                                              CASE
                                                  WHEN report_id IS NOT NULL
                                                  THEN 'REPORT'
                                                  ELSE 'WORK_ORDER'
                                              END AS source
                                          FROM workorder_photo
                                          WHERE work_order_id = ?
                                             OR report_id IN (
                                                 SELECT id
                                                 FROM report
                                                 WHERE work_order_id = ?
                                             )
                                          ORDER BY source, position, id
                                          """, (rs, rowNum) -> new PhotoInfo(rs.getLong("id"), rs.getInt("position"),
                                                                             rs.getString("content_type"),
                                                                             rs.getString("source")), workOrderId,
                                  workOrderId);
    }

    // 작업지시 사진 원본 조회
    @Transactional(readOnly = true)
    public PhotoContent getWorkOrderPhoto(Long workOrderId, Long photoId, String bearer) {
        workOrderService.getWorkOrder(workOrderId, bearer);

        return findPhoto("""
                                 SELECT content_type, content
                                 FROM workorder_photo
                                 WHERE id = ?
                                   AND (
                                       work_order_id = ?
                                       OR report_id IN (
                                           SELECT id
                                           FROM report
                                           WHERE work_order_id = ?
                                       )
                                   )
                                 """, photoId, workOrderId, workOrderId);
    }

    private PhotoContent findPhoto(String sql, Object... args) {
        List<PhotoContent> result = jdbcTemplate.query(sql,
                                                       (rs, rowNum) -> new PhotoContent(rs.getString("content_type"),
                                                                                        rs.getBytes("content")), args);

        if (result.isEmpty()) {

            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }

        return result.getFirst();
    }

    private BusinessException invalidInput() {

        return new BusinessException(ErrorCode.INVALID_INPUT);
    }
}