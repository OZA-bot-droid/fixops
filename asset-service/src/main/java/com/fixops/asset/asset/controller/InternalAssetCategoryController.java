package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.service.AssetCategoryInitializationService;
import com.fixops.asset.common.enums.IndustryType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

/** 승인된 조직을 Member 서비스에서 넘겨받아 기본 카테고리를 준비하는 내부 API. */
@RestController
@RequestMapping("/internal/organizations")
@Validated
public class InternalAssetCategoryController {
    private final AssetCategoryInitializationService initialization;
    private final String serviceKey;

    public InternalAssetCategoryController(
            AssetCategoryInitializationService initialization,
            @Value("${fixops.internal.asset-provision-key:}") String serviceKey) {
        this.initialization = initialization;
        this.serviceKey = serviceKey;
    }

    public record InitializeCategoriesRequest(@NotNull IndustryType industryType) {}

    @PostMapping("/{organizationId}/categories/initialize")
    public void initializeCategories(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable @Positive Long organizationId,
            @Valid @RequestBody InitializeCategoriesRequest request) {
        if (serviceKey.length() < 43 || authorization == null || !MessageDigest.isEqual(
                ("Bearer " + serviceKey).getBytes(StandardCharsets.UTF_8), authorization.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
        }
        initialization.initialize(organizationId, request.industryType());
    }
}
