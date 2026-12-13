package com.fixops.workorder.grpc;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.grpc.security.BookingConfirmationVerifier;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

// 사용자 최종 확인 증표 테스트
class BookingConfirmationVerifierTest {

    private static final byte[] TEST_KEY = new byte[32];

    private static final Instant NOW = Instant.parse("2026-12-12T01:00:00Z");

    private static final String HASH = "a".repeat(64);

    private final BookingConfirmationVerifier verifier = new BookingConfirmationVerifier(
            Base64.getEncoder().encodeToString(TEST_KEY));

    // 테스트 전용 확인 증표 발급
    static String sign(String operation, Long actorId, Long organizationId, Long complexId, Long resourceId,
                       String requestKey, String requestHash, Instant expiresAt) throws Exception {

        String[] fields = {"FIXOPS_BOOKING_CONFIRMATION_V1", operation, actorId.toString(), organizationId.toString(), complexId == null ? null : complexId.toString(), resourceId.toString(), requestKey, requestHash, Long.toString(
                expiresAt.getEpochSecond())};

        StringBuilder payload = new StringBuilder();

        for (String field : fields) {

            if (field == null) {
                payload.append("-1:");
            } else {
                payload.append(field.length()).append(":").append(field);
            }
        }

        Mac mac = Mac.getInstance("HmacSHA256");

        mac.init(new SecretKeySpec(TEST_KEY, "HmacSHA256"));

        byte[] signature = mac.doFinal(payload.toString().getBytes(StandardCharsets.UTF_8));

        return expiresAt.getEpochSecond() + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    }

    private String validToken() throws Exception {

        return sign("CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW.plusSeconds(120));
    }

    private void assertDenied(org.junit.jupiter.api.function.Executable action) {

        var ex = assertThrows(BusinessException.class, action);

        assertEquals(ErrorCode.ORG_ACCESS_DENIED, ex.getErrorCode());
    }

    @Test
    void acceptsValidConfirmationToken() throws Exception {

        verifier.verify(validToken(), "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW);
    }

    @Test
    void acceptsValidTokenWithoutComplex() throws Exception {

        String token = sign("CREATE_SCHEDULE", 66L, 12L, null, 26L, "request-001", HASH, NOW.plusSeconds(120));

        verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, null, 26L, "request-001", HASH, NOW);
    }

    @Test
    void rejectsMissingAndMalformedTokens() {

        for (String token : new String[]{null, "", "invalid", "123.invalid"}) {

            assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW));
        }
    }

    @Test
    void rejectsExpiredConfirmationToken() throws Exception {

        String token = sign("CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW.minusSeconds(1));

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsExcessiveValidity() throws Exception {

        String token = sign("CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW.plusSeconds(301));

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsTamperedConfirmationToken() throws Exception {

        String token = validToken();

        int index = token.indexOf('.') + 1;

        char replacement = token.charAt(index) == 'A' ? 'B' : 'A';

        String tampered = token.substring(0, index) + replacement + token.substring(index + 1);

        assertDenied(() -> verifier.verify(tampered, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedOperation() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CANCEL_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedActor() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 67L, 12L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedOrganization() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 13L, 34L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedComplex() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 35L, 26L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedResource() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 27L, "request-001", HASH, NOW));
    }

    @Test
    void rejectsChangedIdempotencyKey() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-002", HASH, NOW));
    }

    @Test
    void rejectsChangedRequestHash() throws Exception {

        String token = validToken();

        assertDenied(() -> verifier.verify(token, "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", "b".repeat(64),
                NOW));
    }

    @Test
    void rejectsUnconfiguredConfirmationKey() {

        var disabledVerifier = new BookingConfirmationVerifier("");

        var ex = assertThrows(BusinessException.class,

                () -> disabledVerifier.verify("test-token", "CREATE_SCHEDULE", 66L, 12L, 34L, 26L, "request-001", HASH,
                        NOW));

        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE, ex.getErrorCode());
    }

    @Test
    void rejectsInvalidConfiguredKey() {

        assertThrows(IllegalStateException.class, () -> new BookingConfirmationVerifier("invalid"));

        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThrows(IllegalStateException.class, () -> new BookingConfirmationVerifier(shortKey));
    }
}