package com.fixops.inventory.stock.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fixops.inventory.common.exception.DependencyUnavailableException;
import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.exception.auth.UnauthenticatedException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Direct internal WorkOrder check; no public detail API fallback. */
@Component
public class HttpWorkOrderClient implements WorkOrderClient {

    private static final Logger log = LoggerFactory.getLogger(HttpWorkOrderClient.class);

    private final RestClient client;
    private final String serviceKey;

    /**
     * Asset 서비스(LocationAuthorization)와 같은 방식으로 RestClient 를 만든다.
     * 시간 제한도 Asset 과 같은 값(연결 2초, 응답 3초)을 기본으로 한다.
     */
    public HttpWorkOrderClient(
            @Value("${fixops.workorder.url:http://127.0.0.1:8083}") String url,
            @Value("${INVENTORY_WORKORDER_SERVICE_KEY:}") String serviceKey,
            @Value("${fixops.workorder.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${fixops.workorder.read-timeout-ms:3000}") long readTimeoutMs) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeoutMs)).followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
        this.serviceKey = serviceKey;
    }

    // WorkOrder 응답 모양 {success, data:{...}}. 필요한 필드만 받고, 모르는 필드는 무시한다
    // (박천보님이 필드를 추가해도 우리 쪽이 깨지지 않게).
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Envelope(Boolean success, Data data) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Data(Long id, Long organizationId, Long complexId, String status, Long assignedTo) {}
    record Scope(long organizationId, Long complexId) {}

    @Override
    public Optional<WorkOrderInfo> findWorkOrder(long organizationId, long workOrderId, WorkOrderCaller caller) {
        if (serviceKey == null || serviceKey.length() < 43)
            throw new DependencyUnavailableException("Inventory WorkOrder service key is missing.");
        if (caller == null || caller.authorization() == null || !caller.authorization().startsWith("Bearer ")
                || caller.authorization().substring(7).isBlank()) throw new UnauthenticatedException();
        Envelope body;
        try {
            body = client.post()
                    .uri("/internal/work-orders/{id}/inventory-check", workOrderId)
                    .header("Authorization", caller.authorization())
                    .header("X-FixOps-Service", "inventory")
                    .header("X-FixOps-Service-Key", serviceKey)
                    .body(new Scope(organizationId, caller.complexId()))
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful() && !status.isError(), (request, response) -> {
                        throw new DependencyUnavailableException("Unexpected WorkOrder HTTP status.");
                    })
                    .body(Envelope.class);
        } catch (RestClientResponseException e) {          // WorkOrder 가 오류 상태 코드로 답한 경우
            int status = e.getStatusCode().value();
            if (status == 404) {
                return Optional.empty();
            }
            if (status == 401) {
                throw new UnauthenticatedException();
            }
            if (status == 403) {
                throw new OrgAccessDeniedException();
            }
            if (status == 400) {
                log.error("WorkOrder request rejected status=400 workOrderId={}", workOrderId);
            } else {
                log.warn("WorkOrder 응답 오류 status={} workOrderId={}", status, workOrderId);
            }
            throw new DependencyUnavailableException("WorkOrder 서비스 응답 오류 (" + status + ")");
        } catch (RestClientException e) {                  // 연결 실패, 시간 초과, 응답 해석 실패
            log.warn("WorkOrder call failed workOrderId={} type={}", workOrderId, e.getClass().getSimpleName());
            throw new DependencyUnavailableException("WorkOrder 서비스에 연결할 수 없습니다.");
        }

        // 200 인데 내용이 비었거나 꼭 필요한 값이 없으면, 믿을 수 없으니 차감하지 않는다 (503)
        if (body == null || !Boolean.TRUE.equals(body.success()) || body.data() == null
                || body.data().id() == null || body.data().organizationId() == null || body.data().status() == null) {
            log.warn("WorkOrder 응답에 필요한 값이 없음 workOrderId={}", workOrderId);
            throw new DependencyUnavailableException("WorkOrder 응답을 확인할 수 없습니다.");
        }

        Data d = body.data();
        if (d.id() != workOrderId || d.organizationId() != organizationId
                || !java.util.Objects.equals(d.complexId(), caller.complexId())
                || !java.util.Set.of("REPORTED","ASSIGNED","IN_PROGRESS","COMPLETED","REJECTED","CANCELLED").contains(d.status()))
            throw new DependencyUnavailableException("Invalid WorkOrder scope or status.");
        // 이름 맞추기: WorkOrder 의 assignedTo → 우리 쪽 assignedTechnicianId
        return Optional.of(new WorkOrderInfo(d.id(), d.organizationId(), d.status(), d.assignedTo()));
    }
}
