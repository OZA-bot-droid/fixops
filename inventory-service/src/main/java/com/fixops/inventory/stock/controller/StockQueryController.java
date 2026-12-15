package com.fixops.inventory.stock.controller;

import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.response.ApiResponse;
import com.fixops.inventory.common.response.PageResult;
import com.fixops.inventory.common.security.CurrentMember;
import com.fixops.inventory.common.security.InventoryAuthorization;
import com.fixops.inventory.common.security.InventoryAuthorization.Operation;
import com.fixops.inventory.stock.dto.MovementResult;
import com.fixops.inventory.stock.dto.UsageHistoryResult;
import com.fixops.inventory.stock.service.StockQueryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 조회 API 입구 (D12, 팀장님 승인 2026-11-27). 읽기 전용.
 *   GET /api/inventory/movements  재고 변동 이력(원장)   ADMIN
 *   GET /api/inventory/usages     작업별 부품 사용 내역   ADMIN, TECHNICIAN
 *
 * 재고를 바꾸는 StockController 와 나눴다 (조회는 잠금·멱등 키가 필요 없다).
 * 사용자 확인: Authorization(JWT) + organizationId(+complexId) → InventoryAuthorization 이 Member 에 확인 (D13).
 */
@RestController
@RequestMapping("/inventory")
@Validated
public class StockQueryController {

    private final StockQueryService queryService;
    private final InventoryAuthorization authorization;

    public StockQueryController(StockQueryService queryService, InventoryAuthorization authorization) {
        this.queryService = queryService;
        this.authorization = authorization;
    }

    /**
     * 재고 변동 이력.
     *   ADMIN      : 조직 전체 (partId 없이도)
     *   TECHNICIAN : 부품 하나의 이력만 (partId 필수, 2026-12-01). 부품 사용 화면에서 SKU·부품명을 눌러 본다.
     *                partId 없이 조직 전체 원장을 보려 하면 403
     * 예) GET /api/inventory/movements?partId=92&type=USAGE&page=0&size=20
     *     GET /api/inventory/movements?q=볼트   (SKU·부품명 검색, 2026-11-30: 화면 쪽 번호 때문에 서버에서 거름)
     *     GET /api/inventory/movements?from=2026-11-30T15:00:00Z&to=2026-12-07T15:00:00Z   (기간, 2026-12-07)
     *       from 포함 · to 미포함, ISO-8601 시각(UTC "Z" 또는 +09:00). 화면이 "시작일 0시 ~ 종료일 다음 날 0시" 로 보낸다
     */
    @GetMapping("/movements")
    public ApiResponse<PageResult<MovementResult>> movements(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,   // 로그인 JWT (Gateway 가 확인한 것)
            @RequestParam(required = false) @Positive Long organizationId,                   // 어느 조직에서 일하는지 (Member 가 확인)
            @RequestParam(required = false) @Positive Long complexId,                        // BUILDING 이면 단지 (권한 확인에만 사용)
            @RequestParam(required = false) @Positive Long partId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_READ);   // ADMIN, TECHNICIAN
        if (!member.isAdmin() && partId == null) {
            throw new OrgAccessDeniedException();   // 기술자는 부품별 이력만
        }

        PageResult<MovementResult> result = queryService.movements(member.organizationId(), partId, type, q,
                parseInstant(from, "from"), parseInstant(to, "to"), page, size);
        return ApiResponse.ok(withActorNames(result, bearerToken, member.organizationId(), complexId));   // 200
    }

    /** 재고 변동 이력의 처리자 이름 채우기 (2026-12-15). 방법은 아래 withUsedByNames 와 같다 */
    private PageResult<MovementResult> withActorNames(PageResult<MovementResult> result, String bearer,
                                                      Long organizationId, Long complexId) {
        if (result == null || result.content().isEmpty()) {
            return result;
        }
        Map<Long, String> names = authorization.memberNames(bearer, organizationId, complexId,
                result.content().stream().map(MovementResult::actorId).toList());
        if (names == null || names.isEmpty()) {
            return result;
        }
        var content = result.content().stream()
                .map(m -> m.actorId() == null ? m : m.withActorName(names.get(m.actorId())))
                .toList();
        return new PageResult<>(content, result.page(), result.size(), result.totalElements());
    }

    /**
     * 작업별 부품 사용 내역 (ADMIN, TECHNICIAN).
     * 예) GET /api/inventory/usages?workOrderId=1045
     * 재고는 조직 단위라, 같은 조직의 기술자는 조직의 사용 내역을 볼 수 있다 (2026-11-27 확정).
     */
    @GetMapping("/usages")
    public ApiResponse<PageResult<UsageHistoryResult>> usages(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,   // 로그인 JWT (Gateway 가 확인한 것)
            @RequestParam(required = false) @Positive Long organizationId,                   // 어느 조직에서 일하는지 (Member 가 확인)
            @RequestParam(required = false) @Positive Long complexId,                        // BUILDING 이면 단지 (권한 확인에만 사용)
            @RequestParam(required = false) @Positive Long workOrderId,
            @RequestParam(required = false) @Positive Long partId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_READ);

        PageResult<UsageHistoryResult> result = queryService.usages(member.organizationId(), workOrderId, partId, page, size);
        return ApiResponse.ok(withUsedByNames(result, bearerToken, member.organizationId(), complexId));   // 200
    }

    /**
     * 처리자 이름 채우기 (2026-12-15).
     *   이 쪽에 나온 회원 번호들을 모아 Member 에 한 번(50명씩) 묻고, 각 줄에 이름을 넣는다.
     *   못 받은 번호는 이름 null → 화면이 "회원 #번호" 로 보여 준다 (목록 조회는 실패하지 않는다)
     */
    private PageResult<UsageHistoryResult> withUsedByNames(PageResult<UsageHistoryResult> result, String bearer,
                                                           Long organizationId, Long complexId) {
        if (result == null || result.content().isEmpty()) {
            return result;
        }
        Map<Long, String> names = authorization.memberNames(bearer, organizationId, complexId,
                result.content().stream().map(UsageHistoryResult::usedBy).toList());
        if (names == null || names.isEmpty()) {
            return result;
        }
        var content = result.content().stream()
                .map(u -> u.usedBy() == null ? u : u.withUsedByName(names.get(u.usedBy())))
                .toList();
        return new PageResult<>(content, result.page(), result.size(), result.totalElements());
    }

    /** 기간 파라미터 읽기. 비었으면 null, 형식이 틀리면 400 (INVALID_INPUT) */
    private static Instant parseInstant(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.time.OffsetDateTime.parse(value.trim()).toInstant();   // 2026-12-07T15:00:00Z, 2026-12-08T00:00:00+09:00
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + " 는 ISO-8601 시각이어야 합니다 (예: 2026-12-07T15:00:00Z).");
        }
    }
}
