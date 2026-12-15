package com.fixops.inventory.common.security;

import com.fixops.inventory.common.exception.DependencyUnavailableException;
import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.exception.auth.UnauthenticatedException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    // ================= 회원 이름 (2026-12-15) =================
    //   재고 기록에는 회원 번호만 있다 (이름은 Member 소유). 기술자는 조직 회원 목록 API 권한이 없어서
    //   서버가 대신 Member 내부 API 에 묻는다: POST /internal/authorization/member-names (context = INVENTORY)
    //   Member 가 "요청한 사용자가 재고 조회(STOCK_READ) 권한이 있는지" 확인한 뒤 같은 조직·단지 회원 이름만 준다.
    //   한 번에 50명까지라 나눠서 묻는다. 실패해도 목록 조회는 막지 않는다 (빈 표 → 화면은 "회원 #번호")

    private static final int MAX_NAME_IDS = 50;   // Member MemberNamesScope.memberIds 최대 개수

    record NamesScope(Long organizationId, Long complexId, Long locationId, String context, List<Long> memberIds) {}
    record NameData(Long memberId, String displayName) {}
    record NamesEnvelope(Boolean success, List<NameData> data) {}

    /** { 회원 번호 → 이름 }. 못 찾은 번호는 표에 없다. 실패하면 그때까지 받은 것만 돌려준다 */
    public Map<Long, String> memberNames(String bearer, Long organizationId, Long complexId, Collection<Long> memberIds) {
        Map<Long, String> names = new HashMap<>();
        List<Long> ids = memberIds.stream().filter(Objects::nonNull).filter(id -> id > 0).distinct().toList();
        if (ids.isEmpty() || bearer == null || organizationId == null || serviceKey.length() < 43) {
            return names;
        }
        for (int from = 0; from < ids.size(); from += MAX_NAME_IDS) {
            List<Long> chunk = new ArrayList<>(ids.subList(from, Math.min(from + MAX_NAME_IDS, ids.size())));
            try {
                NamesEnvelope response = member.post().uri("/internal/authorization/member-names")
                        .header("Authorization", bearer)
                        .header("X-FixOps-Service", "inventory")
                        .header("X-FixOps-Service-Key", serviceKey)
                        .body(new NamesScope(organizationId, complexId, null, "INVENTORY", chunk))
                        .retrieve().body(NamesEnvelope.class);
                if (response != null && Boolean.TRUE.equals(response.success()) && response.data() != null) {
                    response.data().forEach(n -> {
                        if (n.memberId() != null && n.displayName() != null) names.put(n.memberId(), n.displayName());
                    });
                }
            } catch (RestClientException e) {
                log.warn("회원 이름을 받지 못했습니다 (번호로 보여 줍니다): {}", e.getMessage());
                return names;
            }
        }
        return names;
    }

}
