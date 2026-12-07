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
public class AssetLocationClient {

    private final RestClient client;


    public AssetLocationClient(@Value("${fixops.asset.url}") String url) {

        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(
                        HttpClient.Redirect.NEVER).build());

        factory.setReadTimeout(Duration.ofSeconds(3));

        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }


    // Asset 서비스 장소 응답 중 필요한 필드만 사용
    public record LocationData(Long id, Long organizationId, Long complexId, String locationType, String status) {
    }


    // 조직·단지에 속한 장소 조회
    public LocationData findLocation(String bearer, Long organizationId, Long complexId, Long locationId) {

        LocationData[] locations;

        try {

            locations = client.get().uri(builder -> {

                builder.path("/api/locations").queryParam("organizationId", organizationId);

                if (complexId != null) {

                    builder.queryParam("complexId", complexId);
                }

                return builder.build();
            }).header("Authorization", bearer).retrieve().body(LocationData[].class);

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


        if (locations == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        return Arrays.stream(locations)
                .filter(Objects::nonNull)
                .filter(location -> Objects.equals(location.id(), locationId))
                .filter(location -> Objects.equals(location.organizationId(), organizationId))
                .filter(location -> Objects.equals(location.complexId(), complexId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }
}