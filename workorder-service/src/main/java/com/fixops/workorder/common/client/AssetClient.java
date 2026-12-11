package com.fixops.workorder.common.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;

@Component
public class AssetClient {

    private final RestClient client;

    public AssetClient(@Value("${fixops.asset.url}") String url) {

        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(
                        HttpClient.Redirect.NEVER).build());

        factory.setReadTimeout(Duration.ofSeconds(3));

        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    // 장소 응답 데이터
    public record LocationData(Long id, Long organizationId, Long complexId, String locationType, String status) {
    }

    // 설비 응답 데이터
    public record AssetData(Long id, Long organizationId, Long complexId, Long locationId, String name, String status) {
    }

    // 관리자·기술자 장소 조회
    public LocationData findLocation(String bearer, Long organizationId, Long complexId, Long locationId) {

        LocationData[] locations = fetch("/api/locations", bearer, organizationId, complexId, LocationData[].class);

        return Arrays.stream(locations).filter(Objects::nonNull).filter(
                location -> Objects.equals(location.id(), locationId)).filter(
                location -> Objects.equals(location.organizationId(), organizationId)).filter(
                location -> Objects.equals(location.complexId(), complexId)).findFirst().orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    // 조직·단지에 속한 설비 조회
    public AssetData findAsset(String bearer, Long organizationId, Long complexId, Long assetId) {

        if (assetId == null || assetId <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        AssetData[] assets = fetch("/api/assets", bearer, organizationId, complexId, AssetData[].class);

        return Arrays.stream(assets).filter(Objects::nonNull).filter(
                asset -> Objects.equals(asset.id(), assetId)).filter(
                asset -> Objects.equals(asset.organizationId(), organizationId)).filter(
                asset -> Objects.equals(asset.complexId(), complexId)).findFirst().orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    // 작업지시 생성 시 설비 검증
    public void validateWorkOrderAsset(String bearer, Long organizationId, Long complexId, Long locationId,
                                       Long assetId) {

        // 설비 지정은 선택사항
        if (assetId == null) {
            return;
        }

        AssetData asset = findAsset(bearer, organizationId, complexId, assetId);

        // 활성 설비 여부 검증
        if (!"ACTIVE".equals(asset.status())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        // 설비와 작업 위치 일치 여부 검증
        if (!Objects.equals(asset.locationId(), locationId)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    // 활성 장소 조회
    public LocationData findActiveLocation(String bearer, Long organizationId, Long complexId, Long locationId) {

        LocationData location = findLocation(bearer, organizationId, complexId, locationId);

        if (!"ACTIVE".equals(location.status())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        return location;
    }

    // 일반 유저의 본인 세대 조회 및 검증
    public LocationData findHouseholdUnit(String bearer, Long organizationId, Long complexId, Long locationId) {

        // 필수 입력값 검증
        if (organizationId == null || organizationId <= 0 || complexId == null || complexId <= 0 || locationId == null || locationId <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        LocationData location;

        try {

            location = client.get().uri(
                    builder -> builder.path("/api/locations/household-unit").queryParam("organizationId",
                                                                                        organizationId).queryParam(
                            "complexId", complexId).queryParam("locationId", locationId).build()).header(
                    "Authorization", bearer).retrieve().body(LocationData.class);

        } catch (RestClientResponseException ex) {

            int status = ex.getStatusCode().value();

            if (status == 401) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            if (status == 403) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            if (status == 404) {

                throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
            }

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);

        } catch (RestClientException ex) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        // 응답 유효성 검증
        if (location == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        // 조직·단지·세대 일치 여부 검증
        if (!Objects.equals(location.id(), locationId) || !Objects.equals(location.organizationId(),
                                                                          organizationId) || !Objects.equals(
                location.complexId(), complexId)) {

            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }

        // 개인 세대 여부 및 활성 상태 확인
        if (!"UNIT".equals(location.locationType()) || !"ACTIVE".equals(location.status())) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        return location;
    }

    // Asset 서비스 공통 GET 요청
    private <T> T fetch(String path, String bearer, Long organizationId, Long complexId, Class<T> responseType) {

        T response;

        try {

            response = client.get().uri(builder -> {

                builder.path(path).queryParam("organizationId", organizationId);

                if (complexId != null) {

                    builder.queryParam("complexId", complexId);
                }

                return builder.build();
            }).header("Authorization", bearer).retrieve().body(responseType);

        } catch (RestClientResponseException ex) {

            int status = ex.getStatusCode().value();

            if (status == 401) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            if (status == 403) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);

        } catch (RestClientException ex) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        if (response == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        return response;
    }
}
