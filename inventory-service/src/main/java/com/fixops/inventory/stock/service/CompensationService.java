package com.fixops.inventory.stock.service;

import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.security.CurrentMember;
import com.fixops.inventory.part.exception.PartNotFoundException;
import com.fixops.inventory.stock.dto.AdjustmentRequest;
import com.fixops.inventory.stock.dto.ReturnRequest;
import com.fixops.inventory.stock.dto.ReturnResult;
import com.fixops.inventory.stock.dto.StockChangeResult;
import com.fixops.inventory.stock.exception.IdempotencyKeyReuseException;
import com.fixops.inventory.stock.exception.InsufficientStockException;
import com.fixops.inventory.stock.exception.ReturnExceedsUsageException;
import com.fixops.inventory.stock.exception.UsageNotFoundException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 보상 원장 (D14): 반납(STOCK_RETURN, +)과 조정(ADJUSTMENT, ±).
 *
 * 원장은 지우거나 고치지 않는다 (docs/06 "취소는 새 음/양수 보상 원장 기록, 기존 내역 직접 수정 금지").
 * 잘못된 차감은 사용 기록(part_usage)을 그대로 두고, 반대 방향 기록을 새로 덧붙여 바로잡는다.
 * → "재고 = 원장의 합"이 계속 맞고, 언제·누가·왜 바꿨는지가 모두 남는다.
 *
 * 입고·사용과 같은 틀 (StockService): 잠금 → 중복 확인 → 검사 → 수량 변경 → 원장 (한 트랜잭션)
 *
 * 2026-11-30 결정
 *   - 반납은 그 사용을 기록한 본인(기술자)이 확정한다. 관리자도 자기가 기록한 사용만
 *   - 반납해도 사용 기록의 상태(ACTIVE)는 바꾸지 않는다. 반납 합계로 "실제 사용량"을 계산한다
 *   - 조정 사유는 필수 (ADMIN 만)
 *   - 비활성 부품도 반납·조정은 된다 (돌아온 물건은 받아야 하고, 장부는 실제와 맞아야 한다)
 */
@Service
public class CompensationService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public CompensationService(DataSource dataSource, PlatformTransactionManager txManager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.tx = new TransactionTemplate(txManager);
    }

    // ================= 반납 =================

    /**
     * 반납. 사용한 부품을 돌려받아 재고를 늘리고 원장에 STOCK_RETURN(+) 을 남긴다.
     *
     *   1) 사용 기록 확인 : 우리 조직 것인가 (404), 기록한 본인인가 (403)
     *   2) 잠금           : 그 부품의 재고 행 FOR UPDATE
     *   3) 중복           : 같은 키면 처음 결과 (200). 내용이 다르면 409
     *   4) 검사           : 이미 반납한 합계 + 이번 수량 ≤ 사용 수량 (넘으면 409 RETURN_QUANTITY_EXCEEDED)
     *   5) 증가 + 원장    : usage_id 로 어느 사용의 반납인지 연결 (V6)
     *
     * WorkOrder 는 부르지 않는다. 반납은 작업이 취소·완료된 뒤에도 일어나고, 물건이 돌아왔는지는 사람이 확인한다.
     */
    public ReturnResult returnUsage(CurrentMember member, ReturnRequest r) {
        long organizationId = member.organizationId();
        int quantity = r.quantity();
        String reason = blankToNull(r.reason());

        // 1) 사용 기록 + 사용한 사람 (part_usage 에는 사람이 없어서 같은 키의 USAGE 원장에서 가져온다, D12 와 같음)
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT u.part_id, u.quantity, u.work_order_id, m.created_by FROM part_usage u "
                        + "LEFT JOIN stock_movement m ON m.organization_id = u.organization_id "
                        + "AND m.operation_key = u.operation_key AND m.movement_type = 'USAGE' "
                        + "WHERE u.id = ? AND u.organization_id = ?",
                r.usageId(), organizationId);
        if (rows.isEmpty()) {
            throw new UsageNotFoundException(r.usageId());              // 없거나 다른 조직 (404)
        }
        Map<String, Object> usage = rows.get(0);
        long partId = ((Number) usage.get("part_id")).longValue();
        int used = ((Number) usage.get("quantity")).intValue();
        long workOrderId = ((Number) usage.get("work_order_id")).longValue();
        Number usedBy = (Number) usage.get("created_by");
        if (usedBy == null || usedBy.longValue() != member.memberId()) {
            throw new OrgAccessDeniedException();                      // 기록한 본인만 반납 확정 (403)
        }

        return tx.execute(status -> {
            // 2) 잠금
            List<Integer> locked = jdbc.queryForList(
                    "SELECT quantity FROM stock_balance WHERE part_id = ? FOR UPDATE", Integer.class, partId);
            if (locked.isEmpty()) {
                throw new PartNotFoundException(partId);
            }
            // 3) 중복
            ReturnResult replay = replayReturn(organizationId, member.memberId(), r, reason);
            if (replay != null) {
                return replay;
            }
            // 4) 반납 합계 검사 (잠근 뒤라 같은 사용을 동시에 반납해도 합계가 넘지 않는다)
            int returned = returnedTotal(r.usageId());
            if (returned + quantity > used) {
                throw new ReturnExceedsUsageException(r.usageId(), used, returned, quantity);
            }
            // 5) 증가 + 원장
            jdbc.update("UPDATE stock_balance SET quantity = quantity + ?, version = version + 1, "
                    + "updated_at = now() WHERE part_id = ?", quantity, partId);
            try {
                return jdbc.queryForObject(
                        "INSERT INTO stock_movement (organization_id, part_id, movement_type, quantity_delta, "
                                + "work_order_id, usage_id, operation_key, created_by, note) "
                                + "VALUES (?, ?, 'STOCK_RETURN', ?, ?, ?, ?, ?, ?) RETURNING id, created_at",
                        (rs, i) -> new ReturnResult(rs.getLong("id"), r.usageId(), workOrderId, partId, quantity,
                                returned + quantity, locked.get(0) + quantity,
                                toInstant(rs.getObject("created_at", OffsetDateTime.class)), false),
                        organizationId, partId, quantity, workOrderId, r.usageId(), r.operationKey(),
                        member.memberId(), reason);
            } catch (DuplicateKeyException e) {
                throw new IdempotencyKeyReuseException("operationKey already used: " + r.operationKey());
            }
        });
    }

    private ReturnResult replayReturn(long organizationId, long actorId, ReturnRequest r, String reason) {
        List<ReturnResult> found = jdbc.query(
                "SELECT m.id, m.part_id, m.movement_type, m.quantity_delta, m.usage_id, m.work_order_id, m.created_at, m.created_by, m.note, "
                        + "(SELECT quantity FROM stock_balance WHERE part_id = m.part_id) AS remaining "
                        + "FROM stock_movement m WHERE m.organization_id = ? AND m.operation_key = ?",
                (rs, i) -> {
                    StockReplayPolicy.requireActor(rs.getObject("created_by", Long.class), actorId);
                    boolean same = "STOCK_RETURN".equals(rs.getString("movement_type"))
                            && rs.getLong("usage_id") == r.usageId()
                            && rs.getInt("quantity_delta") == r.quantity()
                            && java.util.Objects.equals(rs.getString("note"), reason);
                    if (!same) {
                        throw new IdempotencyKeyReuseException(
                                "operationKey already used with different content: " + r.operationKey());
                    }
                    return new ReturnResult(rs.getLong("id"), r.usageId(), rs.getLong("work_order_id"),
                            rs.getLong("part_id"), r.quantity(), returnedTotal(r.usageId()), rs.getInt("remaining"),
                            toInstant(rs.getObject("created_at", OffsetDateTime.class)), true);
                },
                organizationId, r.operationKey());
        return found.isEmpty() ? null : found.get(0);
    }

    private int returnedTotal(long usageId) {
        Integer sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity_delta), 0) FROM stock_movement "
                        + "WHERE usage_id = ? AND movement_type = 'STOCK_RETURN'", Integer.class, usageId);
        return sum == null ? 0 : sum;
    }

    // ================= 조정 =================

    /**
     * 재고 조정 (ADMIN). 실사 결과 장부와 실제가 다를 때 차이만큼 ± 원장을 남긴다.
     *   잠금 → 중복 확인 → 조정 후 음수면 409 INSUFFICIENT_STOCK → 수량 변경 → 원장 ADJUSTMENT (사유 = note)
     */
    public StockChangeResult adjust(long organizationId, long actorId, AdjustmentRequest r) {
        int delta = r.quantityDelta();
        if (delta == 0) {
            throw new IllegalArgumentException("조정 수량은 0 이 아니어야 합니다.");
        }
        String reason = blankToNull(r.reason());
        if (reason == null) {
            throw new IllegalArgumentException("조정 사유는 필수입니다.");
        }
        long partId = r.partId();

        return tx.execute(status -> {
            List<Integer> locked = jdbc.queryForList(
                    "SELECT b.quantity FROM stock_balance b JOIN part p ON p.id = b.part_id "
                            + "WHERE b.part_id = ? AND p.organization_id = ? FOR UPDATE OF b",
                    Integer.class, partId, organizationId);
            if (locked.isEmpty()) {
                throw new PartNotFoundException(partId);                // 없거나 다른 조직 (404)
            }
            StockChangeResult replay = replayAdjustment(organizationId, actorId, r, reason);
            if (replay != null) {
                return replay;
            }
            int current = locked.get(0);
            if (current + delta < 0) {
                throw new InsufficientStockException(
                        "adjustment below zero: partId=" + partId + ", current=" + current + ", delta=" + delta);
            }
            jdbc.update("UPDATE stock_balance SET quantity = quantity + ?, version = version + 1, "
                    + "updated_at = now() WHERE part_id = ?", delta, partId);
            try {
                return jdbc.queryForObject(
                        "INSERT INTO stock_movement (organization_id, part_id, movement_type, quantity_delta, "
                                + "operation_key, created_by, note) VALUES (?, ?, 'ADJUSTMENT', ?, ?, ?, ?) "
                                + "RETURNING id, created_at",
                        (rs, i) -> new StockChangeResult(rs.getLong("id"), partId, delta, current + delta,
                                toInstant(rs.getObject("created_at", OffsetDateTime.class)), false),
                        organizationId, partId, delta, r.operationKey(), actorId, reason);
            } catch (DuplicateKeyException e) {
                throw new IdempotencyKeyReuseException("operationKey already used: " + r.operationKey());
            }
        });
    }

    private StockChangeResult replayAdjustment(long organizationId, long actorId, AdjustmentRequest r, String reason) {
        List<StockChangeResult> found = jdbc.query(
                "SELECT m.id, m.part_id, m.movement_type, m.quantity_delta, m.created_at, m.created_by, m.note, "
                        + "(SELECT quantity FROM stock_balance WHERE part_id = m.part_id) AS remaining "
                        + "FROM stock_movement m WHERE m.organization_id = ? AND m.operation_key = ?",
                (rs, i) -> {
                    StockReplayPolicy.requireActor(rs.getObject("created_by", Long.class), actorId);
                    boolean same = "ADJUSTMENT".equals(rs.getString("movement_type"))
                            && rs.getLong("part_id") == r.partId()
                            && rs.getInt("quantity_delta") == r.quantityDelta()
                            && java.util.Objects.equals(rs.getString("note"), reason);
                    if (!same) {
                        throw new IdempotencyKeyReuseException(
                                "operationKey already used with different content: " + r.operationKey());
                    }
                    return new StockChangeResult(rs.getLong("id"), r.partId(), r.quantityDelta(), rs.getInt("remaining"),
                            toInstant(rs.getObject("created_at", OffsetDateTime.class)), true);
                },
                organizationId, r.operationKey());
        return found.isEmpty() ? null : found.get(0);
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
