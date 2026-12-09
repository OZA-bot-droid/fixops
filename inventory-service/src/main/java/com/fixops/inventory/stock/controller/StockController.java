package com.fixops.inventory.stock.controller;

import com.fixops.inventory.common.response.ApiResponse;
import com.fixops.inventory.common.security.CurrentMember;
import com.fixops.inventory.common.security.InventoryAuthorization;
import com.fixops.inventory.common.security.InventoryAuthorization.Operation;
import com.fixops.inventory.stock.dto.AdjustmentRequest;
import com.fixops.inventory.stock.dto.ReturnRequest;
import com.fixops.inventory.stock.dto.ReturnResult;
import com.fixops.inventory.stock.service.CompensationService;
import com.fixops.inventory.stock.dto.ReceiptRequest;
import com.fixops.inventory.stock.dto.StockChangeResult;
import com.fixops.inventory.stock.dto.UsageBatchRequest;
import com.fixops.inventory.stock.dto.UsageBatchResult;
import com.fixops.inventory.stock.dto.UsageRequest;
import com.fixops.inventory.stock.dto.UsageResult;
import com.fixops.inventory.stock.service.StockService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재고 변동 API 입구 (OpenAPI: POST /api/inventory/receipts, POST /api/inventory/usages).
 * Gateway 가 /api 를 떼고 넘기므로 이 서비스에는 /inventory/... 로 도착한다.
 */
@RestController
@Validated   // @RequestParam 의 @Positive 검증을 동작시킨다
@RequestMapping("/inventory")
public class StockController {

    private final StockService stockService;
    private final CompensationService compensation;   // 반납·조정 (D14 보상 원장)
    private final InventoryAuthorization authorization;

    public StockController(StockService stockService, CompensationService compensation,
                           InventoryAuthorization authorization) {
        this.stockService = stockService;
        this.compensation = compensation;
        this.authorization = authorization;
    }

    /**
     * 입고 (ADMIN 만).
     *   새로 처리하면 201, 같은 키로 다시 오면(재시도) 처음 결과를 200 으로 돌려준다.
     *
     * Idempotency-Key 헤더와 본문 operationKey 는 같은 값이어야 한다 (D7 결정).
     * 두 값이 다르면 어느 것이 진짜인지 알 수 없으므로 400 으로 거부한다.
     */
    @PostMapping("/receipts")
    public ResponseEntity<ApiResponse<StockChangeResult>> receive(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,   // 로그인 JWT (Gateway 가 확인한 것)
            @RequestParam(required = false) @Positive Long organizationId,                   // 어느 조직에서 일하는지 (Member 가 확인)
            @RequestParam(required = false) @Positive Long complexId,                        // BUILDING 이면 단지 (권한 확인에만 사용)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ReceiptRequest request) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_WRITE);

        if (!idempotencyKey.equals(request.operationKey())) {
            throw new IllegalArgumentException("Idempotency-Key 와 operationKey 가 다릅니다.");
        }

        StockChangeResult result = stockService.receive(member.organizationId(), member.memberId(), request);

        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.ok(result));
    }

    /**
     * 부품 사용 = 재고 차감 (ADMIN 또는 배정된 TECHNICIAN, D8).
     *   새로 처리하면 201, 같은 키로 다시 오면(재시도) 처음 결과를 200 으로 돌려준다 (입고와 같음).
     *
     * 여기서는 역할(ADMIN/TECHNICIAN)과 헤더 키만 확인한다.
     * "배정된 기사인가, 작업이 배정·진행 중인가"는 WorkOrder 정보가 있어야 알 수 있어서 StockService.use() 가 확인한다.
     */
    @PostMapping("/usages")
    public ResponseEntity<ApiResponse<UsageResult>> use(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,   // 로그인 JWT (Gateway 가 확인한 것)
            @RequestParam(required = false) @Positive Long organizationId,                   // 어느 조직에서 일하는지 (Member 가 확인)
            @RequestParam(required = false) @Positive Long complexId,                        // BUILDING 이면 단지 (권한 확인에만 사용)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody UsageRequest request) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_USAGE);

        if (!idempotencyKey.equals(request.operationKey())) {
            throw new IllegalArgumentException("Idempotency-Key 와 operationKey 가 다릅니다.");
        }

        UsageResult result = stockService.use(member, request, bearerToken);

        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.ok(result));
    }

    /**
     * 묶음 부품 사용 (2026-12-07). 한 작업에서 쓴 부품 여러 개(최대 20개)를 한 번에 차감한다.
     *   전부 성공하면 201, 같은 키로 다시 오면 처음 결과를 200. 하나라도 안 되면 아무것도 차감하지 않는다.
     *   권한·작업 확인은 한 개 사용과 같다 (ADMIN, 또는 그 작업에 배정된 TECHNICIAN / 배정·진행 중인 작업만).
     */
    @PostMapping("/usages/batch")
    public ResponseEntity<ApiResponse<UsageBatchResult>> useBatch(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,
            @RequestParam(required = false) @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody UsageBatchRequest request) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_USAGE);

        if (!idempotencyKey.equals(request.operationKey())) {
            throw new IllegalArgumentException("Idempotency-Key 와 operationKey 가 다릅니다.");
        }

        UsageBatchResult result = stockService.useBatch(member, request, bearerToken);

        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.ok(result));
    }

    /**
     * 반납 (D14). 사용한 부품이 실제로 돌아왔을 때, 그 사용을 기록한 본인이 확정한다.
     *   재고 +, 원장 STOCK_RETURN. 사용 기록은 바꾸지 않는다. 새로 201, 재시도 200.
     *   남의 사용 403, 없는 사용 404, 사용량 초과 409 RETURN_QUANTITY_EXCEEDED
     */
    @PostMapping("/returns")
    public ResponseEntity<ApiResponse<ReturnResult>> returnUsage(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,
            @RequestParam(required = false) @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody ReturnRequest request) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_USAGE);   // ADMIN, TECHNICIAN

        if (!idempotencyKey.equals(request.operationKey())) {
            throw new IllegalArgumentException("Idempotency-Key 와 operationKey 가 다릅니다.");
        }
        ReturnResult result = compensation.returnUsage(member, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(ApiResponse.ok(result));
    }

    /**
     * 재고 조정 (D14, ADMIN). 실사로 장부와 실제가 다를 때 차이만큼 ±. 사유 필수.
     *   조정 후 음수 409 INSUFFICIENT_STOCK. 새로 201, 재시도 200.
     */
    @PostMapping("/adjustments")
    public ResponseEntity<ApiResponse<StockChangeResult>> adjust(
            @RequestHeader(value = "Authorization", required = false) String bearerToken,
            @RequestParam(required = false) @Positive Long organizationId,
            @RequestParam(required = false) @Positive Long complexId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody AdjustmentRequest request) {

        CurrentMember member = authorization.requireOperation(bearerToken, organizationId, complexId, Operation.STOCK_WRITE);

        if (!idempotencyKey.equals(request.operationKey())) {
            throw new IllegalArgumentException("Idempotency-Key 와 operationKey 가 다릅니다.");
        }
        StockChangeResult result = compensation.adjust(member.organizationId(), member.memberId(), request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(ApiResponse.ok(result));
    }
}
