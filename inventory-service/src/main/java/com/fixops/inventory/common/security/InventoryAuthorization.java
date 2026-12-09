package com.fixops.inventory.common.security;

import com.fixops.inventory.common.exception.DependencyUnavailableException;
import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.exception.auth.UnauthenticatedException;
import java.net.http.HttpClient;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Inventory's single operation-specific authorization entry point.
 * Member verifies live membership, exact operation and administrator grants
 * using the caller JWT and Inventory service credential.
 * Inventory data is organization-scoped; complexId is validated request context.
 * Never fall back to the legacy membership-only endpoint.
 */
@Component
public class InventoryAuthorization {

    private static final Logger log = LoggerFactory.getLogger(InventoryAuthorization.class);

    private final RestClient member;
    private final String serviceKey;

    public InventoryAuthorization(
            @Value("${fixops.member.url:http://127.0.0.1:8081}") String memberUrl,
            @Value("${fixops.internal.inventory-authz-key:}") String serviceKey) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.member = RestClient.builder().baseUrl(memberUrl).requestFactory(factory).build();
        this.serviceKey = serviceKey;
        if (serviceKey.length() < 43) {
            // 시작은 되게 두고, 요청이 오면 503 으로 알린다 (Asset 과 같음). 로그로 미리 알려 둔다
            log.warn("INVENTORY_AUTHZ_KEY 가 비어 있거나 짧습니다. 권한 확인 요청이 모두 503 이 됩니다.");
        }
    }


    /** Explicit operation allowlist; technician access is restricted per operation. */
    public enum Operation {
        PART_READ(true), PART_WRITE(false), PART_DEACTIVATE(true), STOCK_READ(true), STOCK_WRITE(false), STOCK_USAGE(true),
        PART_REQUEST_READ(true), PART_REQUEST_WRITE(true), PART_REQUEST_APPROVE(false),
        PART_REQUEST_APPROVE_CHANGE(false);
        private final boolean technician;
        Operation(boolean technician) { this.technician = technician; }
    }

    record OperationScope(Long organizationId, Long complexId, String operation) {}
    record OperationDecision(Long memberId, Long membershipId, Long organizationId, Long complexId,
            String organizationKind, String role, Boolean allowed, String accountType,
            String adminKind, String operation) {}
    record OperationEnvelope(Boolean success, OperationDecision data) {}

    public CurrentMember requireOperation(String bearer, Long organizationId, Long complexId, Operation operation) {
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.substring(7).isBlank())
            throw new UnauthenticatedException();
        if (organizationId == null || organizationId <= 0 || (complexId != null && complexId <= 0) || operation == null)
            throw new IllegalArgumentException("Invalid inventory authorization scope");
        if (serviceKey.length() < 43)
            throw new DependencyUnavailableException("권한 확인 설정(INVENTORY_AUTHZ_KEY)이 없습니다.");
        OperationEnvelope response;
        try {
            response = member.post().uri("/internal/authorization/inventory-operation/check")
                    .header("Authorization", bearer)
                    .header("X-FixOps-Service", "inventory")
                    .header("X-FixOps-Service-Key", serviceKey)
                    .body(new OperationScope(organizationId, complexId, operation.name()))
                    .retrieve().onStatus(status -> !status.is2xxSuccessful() && !status.isError(), (request, reply) -> {
                        throw new DependencyUnavailableException("Unexpected Member HTTP status.");
                    }).body(OperationEnvelope.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 401) throw new UnauthenticatedException();
            if (e.getStatusCode().value() == 403) throw new OrgAccessDeniedException();
            throw new DependencyUnavailableException("권한을 확인할 수 없습니다.");
        } catch (RestClientException e) {
            throw new DependencyUnavailableException("권한을 확인할 수 없습니다.");
        }
        if (response == null || !Boolean.TRUE.equals(response.success()) || response.data() == null)
            throw new DependencyUnavailableException("권한 확인 응답이 올바르지 않습니다.");
        return validateOperation(response.data(), organizationId, complexId, operation);
    }

    static CurrentMember validateOperation(OperationDecision d, Long org, Long complex, Operation operation) {
        if (d == null || operation == null || org == null || org <= 0 || (complex != null && complex <= 0)
                || !Boolean.TRUE.equals(d.allowed()) || d.memberId() == null || d.memberId() <= 0
                || d.membershipId() == null || d.membershipId() <= 0
                || !java.util.Objects.equals(org, d.organizationId())
                || !java.util.Objects.equals(complex, d.complexId())
                || !operation.name().equals(d.operation()) || !"PERSONAL".equals(d.accountType()))
            throw new OrgAccessDeniedException();
        boolean knownKind = "BUILDING".equals(d.organizationKind()) || "FACTORY".equals(d.organizationKind());
        boolean admin = knownKind && ("BUILDING".equals(d.organizationKind()) || complex == null)
                && "ADMIN".equals(d.role())
                && ("OWNER".equals(d.adminKind()) || "DELEGATED".equals(d.adminKind()));
        boolean technician = operation.technician && "TECHNICIAN".equals(d.role()) && d.adminKind() == null
                && ("BUILDING".equals(d.organizationKind()) && complex != null
                    || "FACTORY".equals(d.organizationKind()) && complex == null);
        if (!admin && !technician) throw new OrgAccessDeniedException();
        return new CurrentMember(d.memberId(), d.role(), d.organizationId(), d.complexId());
    }

}
