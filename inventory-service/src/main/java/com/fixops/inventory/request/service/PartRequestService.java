package com.fixops.inventory.request.service;

import com.fixops.inventory.common.response.PageResult;
import com.fixops.inventory.part.entity.PartStatus;
import com.fixops.inventory.part.exception.DuplicateSkuException;
import com.fixops.inventory.part.exception.PartInactiveException;
import com.fixops.inventory.part.exception.PartNotFoundException;
import com.fixops.inventory.request.dto.PartReactivationRequest;
import com.fixops.inventory.request.dto.PartRequestCreateRequest;
import com.fixops.inventory.request.dto.PartRequestImageFile;
import com.fixops.inventory.request.dto.PartRequestImageInfo;
import com.fixops.inventory.request.dto.PartRequestResult;
import com.fixops.inventory.request.exception.PartReactivationConflictException;
import com.fixops.inventory.request.exception.PartRequestAlreadyDecidedException;
import com.fixops.inventory.request.exception.PartRequestNotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * 부품 요청 (D12~D14, 2026-11-27 팀장 승인). TECHNICIAN 이 요청하고 ADMIN 이 승인·반려한다.
 *
 * 재고와의 관계
 *   요청·승인·반려는 재고(stock_balance)와 원장(stock_movement)을 건드리지 않는다.
 *   승인은 "사 오겠다"는 기록일 뿐이고, 실제로 들어온 수량은 관리자가 입고로 따로 등록한다.
 *   그래야 원장에는 실제로 들어온 수량만 남는다.
 *
 * 동시성
 *   승인·반려는 "UPDATE ... WHERE status = 'REQUESTED'" 한 문장으로 처리한다.
 *   관리자 두 명이 동시에 눌러도 DB 가 한 줄씩 처리하므로 한 명만 바뀌고, 나머지는 0줄 → 409.
 *   (재고처럼 SELECT FOR UPDATE 로 먼저 잠글 필요가 없다. 확인과 변경이 한 문장 안에 있기 때문)
 */
@Service
public class PartRequestService {

    private static final Set<String> STATUSES = Set.of("REQUESTED", "APPROVED", "REJECTED");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;            // 요청 + 사진을 한 번에 저장 (하나라도 실패하면 전부 취소)
    private final PartRequestImageStore images;      // 첨부 사진 (DB 저장)

    public PartRequestService(DataSource dataSource, PlatformTransactionManager txManager) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.tx = new TransactionTemplate(txManager);
        this.images = new PartRequestImageStore(jdbc);
    }

    /** 요청 등록 (사진 없이) */
    public PartRequestResult create(long organizationId, long memberId, PartRequestCreateRequest r) {
        return create(organizationId, memberId, r, List.of());
    }

    /**
     * 요청 등록. 등록된 부품이면 부품 정보로, 새 부품이면 보낸 값으로 저장한다.
     * 사진(1장)은 먼저 검사하고, 요청과 같은 트랜잭션으로 저장한다 → 사진 저장이 실패하면 요청도 남지 않는다
     */
    public PartRequestResult create(long organizationId, long memberId, PartRequestCreateRequest r, List<MultipartFile> files) {
        List<MultipartFile> photos = files == null ? List.of() : files.stream().filter(f -> f != null && !f.isEmpty()).toList();
        PartRequestImageStore.validate(photos);   // 잘못된 사진이면 아무것도 저장하기 전에 400
        String partName;
        String sku;
        String category;
        String unit;
        Integer safetyStock;

        if (r.partId() != null) {
            // 등록된 부품: 같은 조직의 부품인지 확인하고, 이름·SKU 등은 지금 부품 정보로 채운다 (요청 당시 모습을 남김)
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT sku, name, category, unit, safety_stock, status FROM part WHERE id = ? AND organization_id = ?",
                    r.partId(), organizationId);
            if (rows.isEmpty()) {
                throw new PartNotFoundException(r.partId());   // 없거나 다른 조직 부품 → 404
            }
            Map<String, Object> p = rows.get(0);
            if (!"ACTIVE".equals(p.get("status"))) {
                throw new PartInactiveException(r.partId());   // 사용 중지된 부품은 요청할 수 없다 (409, 2026-12-01)
            }
            partName = (String) p.get("name");
            sku = (String) p.get("sku");
            unit = (String) p.get("unit");
            // 안전 재고·분류: 기술자가 지금 값과 다르게 보냈을 때만 "변경 제안"으로 저장하고, 아니면 비워 둔다 (2026-12-04)
            //   부품 자체는 바꾸지 않는다. 관리자가 [입고 등록]에서 저장하거나, 수량 0 요청을 승인할 때 바뀐다.
            //   비워 두는 이유: 요청 당시 값을 적어 두면 승인할 때 그 사이 관리자가 바꾼 값을 되돌려 버린다.
            //   분류 "" 는 "분류를 없애자"는 제안이다.
            int currentSafety = ((Number) p.get("safety_stock")).intValue();
            String currentCategory = p.get("category") == null ? "" : (String) p.get("category");
            safetyStock = (r.safetyStock() != null && r.safetyStock() != currentSafety) ? r.safetyStock() : null;
            String proposedCategory = r.category() == null ? null : r.category().trim();
            category = (proposedCategory != null && !proposedCategory.equals(currentCategory)) ? proposedCategory : null;
            // 수량 0: 안전 재고·분류·사진 중 하나는 바꿔야 한다 (아무것도 안 바꾸면 요청할 것이 없다)
            if (r.quantity() == 0 && safetyStock == null && category == null && photos.isEmpty()) {
                throw new IllegalArgumentException("수량이 0이면 안전 재고·분류·사진 중 하나는 바꿔서 요청해야 합니다.");
            }
        } else {
            // 새 부품: 부품명·SKU 필수. 이미 있는 SKU 면 "목록에서 고르라"는 뜻으로 409 (기존 부품 번호를 알려 준다)
            partName = requireText(r.partName(), "partName");
            sku = requireText(r.sku(), "sku");
            List<Map<String, Object>> dup = jdbc.queryForList(
                    "SELECT id, status FROM part WHERE organization_id = ? AND lower(sku) = lower(?)", organizationId, sku);
            if (!dup.isEmpty()) {
                throw new DuplicateSkuException(sku, ((Number) dup.get(0).get("id")).longValue(),
                        PartStatus.valueOf((String) dup.get(0).get("status")));
            }
            if (r.quantity() == 0) {
                throw new IllegalArgumentException("새 부품은 수량을 1개 이상 요청해야 합니다.");
            }
            category = blankToNull(r.category());
            unit = blankToNull(r.unit());
            safetyStock = r.safetyStock() == null ? 0 : r.safetyStock();
        }

        String finalName = partName, finalSku = sku, finalCategory = category, finalUnit = unit;
        Integer finalSafety = safetyStock;
        PartRequestResult saved = tx.execute(status -> {
            PartRequestResult created = jdbc.queryForObject(
                    "INSERT INTO part_request (organization_id, part_id, part_name, sku, category, unit, safety_stock, "
                            + "quantity, work_order_id, reason, requested_by) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING *",
                    ROW, organizationId, r.partId(), finalName, finalSku, finalCategory, finalUnit, finalSafety,
                    r.quantity(), r.workOrderId(), blankToNull(r.reason()), memberId);
            images.save(organizationId, created.requestId(), photos);
            return created;
        });
        return attachImages(List.of(saved)).get(0);
    }

    /**
     * 다시 사용 요청 (TECHNICIAN·ADMIN, 2026-12-02). 사용 중지된 부품을 다시 쓰게 해 달라고 관리자에게 요청한다.
     *   부품은 바꾸지 않는다. 관리자가 승인할 때 ACTIVE 로 바뀐다 (다시 사용은 관리자만, 2026-12-01 결정)
     *   - 없거나 다른 조직 부품 → 404
     *   - 이미 사용 중인 부품 → 409
     *   - 같은 부품에 처리 전 요청이 이미 있음 → 409 (V7 부분 유일 색인. 동시에 눌러도 한 건만 남는다)
     */
    public PartRequestResult requestReactivation(long organizationId, long memberId, PartReactivationRequest r) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT sku, name, category, unit, safety_stock, status FROM part WHERE id = ? AND organization_id = ?",
                r.partId(), organizationId);
        if (rows.isEmpty()) {
            throw new PartNotFoundException(r.partId());
        }
        Map<String, Object> p = rows.get(0);
        if (!"INACTIVE".equals(p.get("status"))) {
            throw new PartReactivationConflictException("이미 사용 중인 부품입니다.");
        }
        try {
            PartRequestResult created = jdbc.queryForObject(
                    "INSERT INTO part_request (organization_id, part_id, part_name, sku, category, unit, safety_stock, "
                            + "quantity, reason, requested_by, request_type) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, 'REACTIVATE') RETURNING *",
                    ROW, organizationId, r.partId(), p.get("name"), p.get("sku"), p.get("category"), p.get("unit"),
                    p.get("safety_stock"), blankToNull(r.reason()), memberId);
            return attachImages(List.of(created)).get(0);
        } catch (DuplicateKeyException e) {
            throw new PartReactivationConflictException("이미 다시 사용 요청을 보냈습니다. 관리자 처리를 기다려 주세요.");
        }
    }

    /** 첨부 사진 한 장 (TECHNICIAN 은 onlyRequester 에 자기 번호를 넣어 자기 요청만) */
    public PartRequestImageFile image(long organizationId, long requestId, long imageId, Long onlyRequester) {
        return images.load(organizationId, requestId, imageId, onlyRequester);
    }

    // 결과들에 사진 정보를 붙인다 (한 번의 쿼리로)
    private List<PartRequestResult> attachImages(List<PartRequestResult> results) {
        Map<Long, List<PartRequestImageInfo>> byRequest = images.infos(results.stream().map(PartRequestResult::requestId).toList());
        return results.stream().map(x -> x.withImages(byRequest.getOrDefault(x.requestId(), List.of()))).toList();
    }

    /**
     * 요청 목록 (최신순).
     * @param requestedBy 주면 그 사람의 요청만 (TECHNICIAN 은 항상 자기 것만). null 이면 조직 전체 (ADMIN)
     * @param status      REQUESTED / APPROVED / REJECTED. null 이면 전체
     */
    public PageResult<PartRequestResult> list(long organizationId, Long requestedBy, String status, int page, int size) {
        if (status != null && !STATUSES.contains(status)) {
            throw new IllegalArgumentException("status 는 REQUESTED, APPROVED, REJECTED 중 하나여야 합니다.");
        }
        StringBuilder where = new StringBuilder(" FROM part_request WHERE organization_id = ?");
        List<Object> args = new ArrayList<>(List.of(organizationId));
        if (requestedBy != null) {
            where.append(" AND requested_by = ?");
            args.add(requestedBy);
        }
        if (status != null) {
            where.append(" AND status = ?");
            args.add(status);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + where, Long.class, args.toArray());

        args.add(size);
        args.add((long) page * size);
        // received_quantity: 이 요청으로 입고한 원장의 수량 (2026-12-07). 요청 수량과 다를 수 있어서 따로 보여 준다
        List<PartRequestResult> content = jdbc.query(
                "SELECT *, (SELECT m.quantity_delta FROM stock_movement m WHERE m.id = part_request.received_movement_id) "
                        + "AS received_quantity" + where + " ORDER BY requested_at DESC, id DESC LIMIT ? OFFSET ?", ROW, args.toArray());
        return new PageResult<>(attachImages(content), page, size, total == null ? 0 : total);
    }

    /**
     * 승인 (ADMIN). 재고는 바꾸지 않는다. 같은 트랜잭션에서
     *   - 다시 사용 요청(REACTIVATE)이면 부품을 ACTIVE 로
     *   - 수량 0 요청(정보 변경, 2026-12-04)이면 제안한 안전 재고·분류·사진을 부품에 반영
     */
    public PartRequestResult approve(long organizationId, long adminId, long requestId, Runnable authorizePartChange) {
        java.util.Objects.requireNonNull(authorizePartChange);
        return decide(organizationId, adminId, requestId, "APPROVED", null, authorizePartChange);
    }

    /**
     * 반려 (ADMIN). 사유 필수.
     * 승인 취소 (2026-12-07): 승인했지만 아직 입고하지 않은 일반 부품 요청(STOCK, 수량 1 이상)도 반려할 수 있다.
     *   예) 거래처 품절·단종으로 들여올 수 없을 때. 상태는 REJECTED 가 되고, 사유 앞에 "승인 취소: " 를 붙여
     *   처음부터 반려된 요청과 구분한다 (DB 변경 없이, 화면이 이 글자를 보고 "승인 취소" 로 보여 준다).
     *   다시 사용 요청·정보 변경 요청(수량 0)은 승인할 때 부품이 이미 바뀌어서 취소할 수 없다.
     *   이미 입고한 요청은 취소할 수 없다 (409). 입고와 동시에 들어오면 행 잠금으로 둘 중 하나만 된다.
     */
    public PartRequestResult reject(long organizationId, long adminId, long requestId, String rejectReason) {
        return decide(organizationId, adminId, requestId, "REJECTED", requireText(rejectReason, "rejectReason"), null);
    }

    private PartRequestResult decide(long organizationId, long adminId, long requestId, String next, String rejectReason,
                                     Runnable authorizePartChange) {
        // 확인(REQUESTED 인가)과 변경을 한 문장으로. 바뀐 줄이 없으면 아래에서 이유를 구분한다
        // 다시 사용 승인은 "요청 승인 + 부품 ACTIVE" 를 한 트랜잭션으로 (둘 중 하나만 되는 일이 없게)
        List<PartRequestResult> updated = tx.execute(status -> {
            List<PartRequestResult> rows = "REJECTED".equals(next)
                    // 반려: 요청됨이거나, 승인됐지만 입고 전인 일반 요청 (승인 취소). 승인 취소면 사유 앞에 표시 (칸은 500자까지)
                    ? jdbc.query(
                    "UPDATE part_request SET status = 'REJECTED', "
                            + "reject_reason = CASE WHEN status = 'APPROVED' THEN LEFT(? || CAST(? AS VARCHAR), 500) ELSE CAST(? AS VARCHAR) END, "
                            + "decided_by = ?, decided_at = now() "
                            + "WHERE id = ? AND organization_id = ? AND (status = 'REQUESTED' OR (status = 'APPROVED' "
                            + "AND request_type = 'STOCK' AND quantity > 0 AND received_movement_id IS NULL)) RETURNING *",
                    ROW, APPROVAL_CANCEL_PREFIX, rejectReason, rejectReason, adminId, requestId, organizationId)
                    : jdbc.query(
                    "UPDATE part_request SET status = ?, reject_reason = ?, decided_by = ?, decided_at = now() "
                            + "WHERE id = ? AND organization_id = ? AND status = 'REQUESTED' RETURNING *",
                    ROW, next, rejectReason, adminId, requestId, organizationId);
            // UPDATE RETURNING locks the exact request in this transaction. If the combined
            // authorization fails, TransactionTemplate rolls back the status update as well.
            if (!rows.isEmpty() && "APPROVED".equals(next) && requiresPartChange(rows.get(0))) {
                authorizePartChange.run();
            }
            if (!rows.isEmpty() && "APPROVED".equals(next) && "REACTIVATE".equals(rows.get(0).requestType())) {
                jdbc.update("UPDATE part SET status = 'ACTIVE', updated_at = now() WHERE id = ? AND organization_id = ?",
                        rows.get(0).partId(), organizationId);
            }
            if (!rows.isEmpty() && "APPROVED".equals(next) && "STOCK".equals(rows.get(0).requestType())
                    && rows.get(0).quantity() == 0 && rows.get(0).partId() != null) {
                applyInfoChange(organizationId, rows.get(0));
            }
            return rows;
        });
        if (updated != null && !updated.isEmpty()) {
            return attachImages(updated).get(0);
        }
        List<String> current = jdbc.queryForList(
                "SELECT status FROM part_request WHERE id = ? AND organization_id = ?", String.class, requestId, organizationId);
        if (current.isEmpty()) {
            throw new PartRequestNotFoundException(requestId);                    // 없거나 다른 조직 → 404
        }
        throw new PartRequestAlreadyDecidedException(requestId, current.get(0));  // 이미 처리됨 → 409
    }

    /**
     * 수량 0 요청 승인 시 제안을 부품에 반영한다 (2026-12-04). decide() 의 트랜잭션 안에서만 부른다.
     *   안전 재고: 제안이 있을 때만 (없으면 그대로)
     *   분류     : 제안이 있을 때만. "" 이면 분류 없음(NULL)
     *   사진     : 요청에 사진이 있으면 부품 사진으로 (있던 사진은 바뀜, PartImageStore.replace 와 같은 방식)
     */
    private void applyInfoChange(long organizationId, PartRequestResult r) {
        jdbc.update("UPDATE part SET safety_stock = COALESCE(?, safety_stock), "
                        + "category = CASE WHEN CAST(? AS VARCHAR) IS NULL THEN category ELSE NULLIF(CAST(? AS VARCHAR), '') END, "
                        + "updated_at = now() WHERE id = ? AND organization_id = ?",
                r.safetyStock(), r.category(), r.category(), r.partId(), organizationId);
        jdbc.update("INSERT INTO part_image (part_id, organization_id, file_name, content_type, size_bytes, data) "
                        + "SELECT ?, organization_id, file_name, content_type, size_bytes, data FROM part_request_image "
                        + "WHERE request_id = ? AND organization_id = ? ORDER BY id LIMIT 1 "
                        + "ON CONFLICT (part_id) DO UPDATE SET file_name = EXCLUDED.file_name, "
                        + "content_type = EXCLUDED.content_type, size_bytes = EXCLUDED.size_bytes, "
                        + "data = EXCLUDED.data, created_at = now()",
                r.partId(), r.requestId(), organizationId);
    }

    static boolean requiresPartChange(PartRequestResult r) {
        return "REACTIVATE".equals(r.requestType())
                || ("STOCK".equals(r.requestType()) && r.quantity() == 0 && r.partId() != null);
    }

    // ---- 도우미 ----

    /** 승인 취소한 요청의 사유 앞에 붙이는 글자 (화면이 이것으로 "승인 취소" 를 알아본다, 2026-12-07) */
    public static final String APPROVAL_CANCEL_PREFIX = "승인 취소: ";

    private static final RowMapper<PartRequestResult> ROW = (rs, i) -> new PartRequestResult(
            rs.getLong("id"), rs.getString("request_type"), nullableLong(rs, "part_id"), rs.getString("part_name"), rs.getString("sku"),
            rs.getString("category"), rs.getString("unit"), nullableInt(rs, "safety_stock"), rs.getInt("quantity"),
            nullableLong(rs, "work_order_id"), rs.getString("reason"), rs.getString("status"),
            rs.getString("reject_reason"), rs.getLong("requested_by"), nullableLong(rs, "decided_by"),
            toInstant(rs.getObject("requested_at", OffsetDateTime.class)),
            toInstant(rs.getObject("decided_at", OffsetDateTime.class)),
            toInstant(rs.getObject("received_at", OffsetDateTime.class)),
            optionalInt(rs, "received_quantity"), List.of());

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " 값이 필요합니다.");
        }
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }

    /**
     * 결과에 없을 수도 있는 칸 (2026-12-07). 목록 조회만 received_quantity 를 함께 고르고,
     * 등록·승인의 RETURNING * 에는 없다 (그때는 입고 전이라 어차피 null)
     */
    private static Integer optionalInt(ResultSet rs, String column) throws SQLException {
        try {
            rs.findColumn(column);
        } catch (SQLException noSuchColumn) {
            return null;
        }
        return nullableInt(rs, column);
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int v = rs.getInt(column);
        return rs.wasNull() ? null : v;
    }

    private static Instant toInstant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
