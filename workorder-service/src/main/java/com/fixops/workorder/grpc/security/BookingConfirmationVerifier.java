package com.fixops.workorder.grpc.security;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;

import java.time.Instant;

import java.util.Base64;


@Component
public class BookingConfirmationVerifier {

    private static final String ALGORITHM = "HmacSHA256";

    // 최대 확인 증표 유효시간: 5분
    private static final long MAX_VALIDITY_SECONDS = 300L;

    private final byte[] signingKey;


    public BookingConfirmationVerifier(@Value("${fixops.grpc.confirmation-key:}") String configuredKey) {

        // 확인 기능이 아직 설정되지 않은 경우
        // 애플리케이션은 실행하되 예약 변경 RPC는 차단
        if (configuredKey == null || configuredKey.isBlank()) {

            this.signingKey = null;

            return;
        }

        try {

            byte[] decodedKey = Base64.getDecoder().decode(configuredKey);

            if (decodedKey.length < 32) {

                throw new IllegalArgumentException("Booking confirmation key must be at least 32 bytes");
            }

            this.signingKey = decodedKey;

        } catch (IllegalArgumentException ex) {

            throw new IllegalStateException("Invalid booking confirmation key configuration", ex);
        }
    }


    // 사용자 최종 확인 증표 검증
    public void verify(String token, String operation, Long actorId, Long organizationId, Long complexId,
                       Long resourceId, String requestKey, String requestHash, Instant now) {

        // 1. 확인 기능 활성화 여부 검증
        if (signingKey == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }

        // 2. 기본 입력값 검증
        if (token == null || token.isBlank() || token.length() > 1024 || operation == null || actorId == null || actorId <= 0 || organizationId == null || organizationId <= 0 || resourceId == null || resourceId <= 0 || requestKey == null || requestKey.isBlank() || requestHash == null || now == null) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }

        try {

            // 3. 증표 형식 확인
            // expiresAt.signature
            String[] parts = token.split("\\.", -1);

            if (parts.length != 2 || !parts[0].matches("[0-9]{1,12}") || !parts[1].matches("[A-Za-z0-9_-]{43}")) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            // 4. 증표 만료 시각
            long expiresAt = Long.parseLong(parts[0]);

            long nowSeconds = now.getEpochSecond();

            if (expiresAt <= nowSeconds || expiresAt - nowSeconds > MAX_VALIDITY_SECONDS) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            // 5. 예약 확인 데이터 구성
            String payload = buildPayload(operation, actorId, organizationId, complexId, resourceId, requestKey,
                                          requestHash, expiresAt);

            // 6. 서버 기준 서명 생성
            Mac mac = Mac.getInstance(ALGORITHM);

            mac.init(new SecretKeySpec(signingKey, ALGORITHM));

            byte[] expectedSignature = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));

            // 7. 사용자 요청에 포함된 서명
            byte[] suppliedSignature = Base64.getUrlDecoder().decode(parts[1]);

            // 8. 서명 비교
            if (!MessageDigest.isEqual(expectedSignature, suppliedSignature)) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

        } catch (IllegalArgumentException ex) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);

        } catch (GeneralSecurityException ex) {

            throw new IllegalStateException("Booking confirmation verification failed", ex);
        }
    }


    // 확인 증표 서명 대상 데이터 구성
    private String buildPayload(String operation, Long actorId, Long organizationId, Long complexId, Long resourceId,
                                String requestKey, String requestHash, long expiresAt) {

        return encode("FIXOPS_BOOKING_CONFIRMATION_V1", operation, String.valueOf(actorId),
                      String.valueOf(organizationId), complexId == null ? null : complexId.toString(),
                      String.valueOf(resourceId), requestKey, requestHash, String.valueOf(expiresAt));
    }


    // 각 필드의 길이를 포함해 데이터 경계 구분
    private String encode(String... values) {

        StringBuilder result = new StringBuilder();

        for (String value : values) {

            if (value == null) {

                result.append("-1:");

            } else {

                result.append(value.length()).append(":").append(value);
            }
        }

        return result.toString();
    }
}