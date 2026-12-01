package com.fixops.member.service;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

/** 조직 승인 정보를 Asset 서비스로 전달해 산업 유형별 기본 카테고리를 준비한다. */
@Component
public class AssetCategoryProvisioningClient {
    private final RestClient client;
    private final String serviceKey;

    public AssetCategoryProvisioningClient(
            @Value("${fixops.asset.url:http://127.0.0.1:8082}") String url,
            @Value("${fixops.internal.asset-provision-key:}") String serviceKey) {
        this.serviceKey = serviceKey;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    public void initialize(long organizationId, String industryType) {
        if (serviceKey.length() < 43) throw unavailable();
        try {
            client.post().uri("/internal/organizations/{organizationId}/categories/initialize", organizationId)
                    .headers(headers -> headers.setBearerAuth(serviceKey))
                    .body(Map.of("industryType", industryType))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException exception) {
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ASSET_CATEGORY_PROVISIONING_FAILED");
    }
}
