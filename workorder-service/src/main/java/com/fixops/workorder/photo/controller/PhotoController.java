package com.fixops.workorder.photo.controller;

import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.photo.service.PhotoService;
import com.fixops.workorder.report.dto.ReportSaveDTO;
import com.fixops.workorder.report.dto.ReportUpdateDTO;
import com.fixops.workorder.workorder.dto.WorkOrderSaveDTO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/work-orders")
@RequiredArgsConstructor
public class PhotoController {

    private final PhotoService photoService;

    // 사진 첨부 신고 등록
    @PostMapping(value = "/report/create", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createReport(@Valid @RequestPart("request") ReportSaveDTO dto,

                                          @RequestPart(value = "images", required = false) List<MultipartFile> images,

                                          @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(photoService.createReport(dto, images, bearer)));
    }

    // 사진 첨부 작업지시 등록
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> createWorkOrder(@Valid @RequestPart("request") WorkOrderSaveDTO dto,

                                             @RequestPart(value = "images", required = false) List<MultipartFile> images,

                                             @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(photoService.createWorkOrder(dto, images, bearer)));
    }

    // 신고 수정 및 사진 교체
    @PatchMapping(value = "/report/{reportId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> updateReport(@PathVariable Long reportId,

                                          @Valid @RequestPart("request") ReportUpdateDTO dto,

                                          @RequestPart(value = "images", required = false) List<MultipartFile> images,

                                          @RequestParam(defaultValue = "false") boolean replaceImages,

                                          @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.ok(
                ApiResponse.success(photoService.updateReport(reportId, dto, images, replaceImages, bearer)));
    }

    // 일반 유저 본인 신고 사진 목록
    @GetMapping("/report/my/{id}/photos")
    public ResponseEntity<?> getMyReportPhotos(@PathVariable Long id,

                                               @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.ok(ApiResponse.success(photoService.getReportPhotos(id, true, bearer)));
    }

    // 일반 유저 본인 신고 사진 원본
    @GetMapping("/report/my/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> getMyReportPhoto(@PathVariable Long id,

                                                   @PathVariable Long photoId,

                                                   @RequestHeader(value = "Authorization", required = false) String bearer) {

        return imageResponse(photoService.getReportPhoto(id, photoId, true, bearer));
    }

    // 관리자·기술자 신고 사진 목록
    @GetMapping("/report/{id}/photos")
    public ResponseEntity<?> getReportPhotos(@PathVariable Long id,

                                             @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.ok(ApiResponse.success(photoService.getReportPhotos(id, false, bearer)));
    }

    // 관리자·기술자 신고 사진 원본
    @GetMapping("/report/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> getReportPhoto(@PathVariable Long id,

                                                 @PathVariable Long photoId,

                                                 @RequestHeader(value = "Authorization", required = false) String bearer) {

        return imageResponse(photoService.getReportPhoto(id, photoId, false, bearer));
    }

    // 작업지시 사진 목록
    @GetMapping("/{id}/photos")
    public ResponseEntity<?> getWorkOrderPhotos(@PathVariable Long id,

                                                @RequestHeader(value = "Authorization", required = false) String bearer) {

        return ResponseEntity.ok(ApiResponse.success(photoService.getWorkOrderPhotos(id, bearer)));
    }

    // 작업지시 사진 원본
    @GetMapping("/{id}/photos/{photoId}")
    public ResponseEntity<byte[]> getWorkOrderPhoto(@PathVariable Long id,

                                                    @PathVariable Long photoId,

                                                    @RequestHeader(value = "Authorization", required = false) String bearer) {

        return imageResponse(photoService.getWorkOrderPhoto(id, photoId, bearer));
    }

    private ResponseEntity<byte[]> imageResponse(PhotoService.PhotoContent photo) {

        return ResponseEntity.ok()

                .contentType(MediaType.parseMediaType(photo.contentType()))

                .contentLength(photo.content().length)

                .cacheControl(CacheControl.noStore())

                .header("X-Content-Type-Options", "nosniff")

                .body(photo.content());
    }
}