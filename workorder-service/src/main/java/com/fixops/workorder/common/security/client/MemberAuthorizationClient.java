package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.dto.AuthorizationResponse;
import com.fixops.workorder.common.security.dto.AuthorizationScope;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;

@Component
public class MemberAuthorizationClient {

    private final RestClient client;

    private final String key;


    public MemberAuthorizationClient(@Value("${fixops.member.url:http://127.0.0.1:8081}") String url,
                                     @Value("${fixops.internal.workorder-authz-key:}") String key) {

        this.key = key;

        // 임시 디버깅 코드 추가
        System.out.println("Member URL: " + url);

        System.out.println(
                "WORKORDER_AUTHZ_KEY length: "
                        + (key == null ? 0 : key.length())
        );

        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(
                                                        HttpClient.Redirect.NEVER).build());

        factory.setReadTimeout(Duration.ofSeconds(3));

        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }


    // Member 서비스 인증 및 인가 검증
    public AuthorizationDecision check(String bearer, AuthorizationScope scope) {

        // 1. Authorization 헤더 검증
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.substring(7).isBlank()) {

            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }


        // 2. 요청 범위 확인
        validateScope(scope);


        // 3. 내부 서비스 인증키 확인
        if (key == null || key.length() < 43) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        AuthorizationResponse response;

        try {

            // 4. Member 내부 권한 검증 API 호출
            response = client.post()
                    .uri("/internal/authorization/check")
                    .header("Authorization", bearer)
                    .header("X-FixOps-Service", "workorder")
                    .header("X-FixOps-Service-Key", key)
                    .body(scope)
                    .retrieve()
                    .body(AuthorizationResponse.class);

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


        // 5. Member 응답 유효성 검증
        if (response == null || !Boolean.TRUE.equals(response.success()) || response.data() == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        AuthorizationDecision decision = response.data();


        // 6. 검증 결과 확인
        if (!Boolean.TRUE.equals(decision.allowed())
                || decision.memberId() == null
                || decision.memberId() <= 0
                || decision.membershipId() == null
                || decision.membershipId() <= 0
                || !Objects.equals(scope.organizationId(), decision.organizationId())
                || decision.role() == null) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        // 7. 검증된 사용자 정보 반환
        return decision;
    }


    // 조직 및 단지·장소 ID 유효성 검증
    private void validateScope(AuthorizationScope scope) {

        if (scope == null || scope.organizationId() == null || scope.organizationId() <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        validateOptionalId(scope.complexId());

        validateOptionalId(scope.locationId());
    }


    private void validateOptionalId(Long id) {

        if (id != null && id <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }
}