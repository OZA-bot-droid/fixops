import api, { unwrap } from "../../api/client";
import { getSnapshot } from "../../api/authSession";
import { orders } from "../workorder/api/workOrderApi";

/**
 * 부품·재고 API (inventory-service, Gateway 경유 /api/inventory/**)
 *   부품 목록·등록·수정, 입고, 부품 사용, 작업별 사용 내역, 재고 변동 이력, 부품 요청
 *   모든 요청은 로그인 JWT(client.js 가 자동으로 붙임) + 조직·단지 범위로 보낸다 (D13)
 */

/**
 * 요청 범위 (D13): 모든 요청에 ?organizationId=&complexId= 를 붙인다.
 * 서버(InventoryAuthorization)가 이 값과 로그인 JWT 로 Member 에 "이 사람이 이 조직·단지의 구성원인가"를 확인한다.
 * complexId 는 BUILDING 조직일 때만. 값은 InventoryPage 가 상단에서 고른 조직·단지로 정해 준다.
 */
let scope = {};
export function setInventoryScope({ organizationId, complexId }) {
  scope = { organizationId, ...(complexId != null ? { complexId } : {}) };
}
export const captureInventoryScope = () => Object.freeze({...scope});
export const isCurrentInventoryScope = captured => captured?.organizationId === scope.organizationId && captured?.complexId === scope.complexId;
const withScope = (params = {}) => ({ ...scope, ...params });

/**
 * 처리자 이름 (2026-12-11)
 *   회원 이름은 Member 서비스 소유라 재고 원장에는 번호(actorId)만 있다.
 *   조직 회원 목록(GET /organizations/{id}/members, ADMIN)을 한 번 받아 { 회원 번호 → 이름 } 표로 만들어 두고 화면에서 바꿔 끼운다.
 *   status=ALL : 지금은 나간 회원이 처리한 옛 기록도 이름이 나오게
 *   못 찾거나 실패하면 지금처럼 "회원 #번호" 로 보인다 (이력 조회 자체는 막지 않는다)
 *   재고 변동 이력의 처리자, 부품 요청 관리의 요청자에 쓴다
 */
let memberNameCache = { orgId: null, promise: null };

async function fetchMemberNames(organizationId) {
  const names = new Map();
  for (let page = 0; page < 50; page++) {               // 100명씩, 최대 5,000명
    const list = unwrap(await api.get(`/organizations/${organizationId}/members`, {
      params: { page, size: 100, status: "ALL" },
    }));
    list.forEach((m) => names.set(Number(m.member_id), m.display_name));
    if (list.length < 100) break;                       // 마지막 쪽
  }
  return names;
}

function getMemberNames() {
  const orgId = scope.organizationId;
  if (orgId == null) return Promise.resolve(new Map());
  if (memberNameCache.orgId !== orgId) {                // 조직이 바뀌면 다시 받는다
    memberNameCache = {
      orgId,
      promise: fetchMemberNames(orgId).catch((error) => {
        // 권한 없음(기술자는 회원 목록을 볼 수 없다)이면 빈 표를 그대로 기억해 다시 부르지 않는다.
        // 그 밖의 실패(서버 장애 등)는 다음 조회 때 다시 시도
        const status = error?.response?.status;
        if (status !== 401 && status !== 403) memberNameCache = { orgId: null, promise: null };
        return new Map();
      }),
    };
  }
  return memberNameCache.promise;
}

const actorLabel = (names, id) => (id ? names.get(Number(id)) || `회원 #${id}` : "—");

// 멱등 키: 화면이 만들어 보낸다. 같은 작업을 재시도할 때는 같은 키를 다시 보낸다 (D7 계약).
export const newOperationKey = (prefix) => `${prefix}-${crypto.randomUUID()}`;

const idem = (key) => ({ headers: { "Idempotency-Key": key }, params: withScope() });

/** 부품 목록 (GET /inventory/parts). status: ACTIVE | INACTIVE | ALL */
export async function listParts({ q = "", status = "ACTIVE", lowStockOnly = false, page = 0, size = 20, sort = "sku,asc" } = {}, signal) {
  return unwrap(await api.get("/inventory/parts", { params: withScope({ q: q || undefined, status, lowStockOnly, page, size, sort }), signal }));
}

/** 부품 등록 (POST /inventory/parts). 등록 직후 수량은 0. image 가 있으면 사진과 함께 (multipart) */
export async function createPart(values, key, image = null) {
  if (!image) return unwrap(await api.post("/inventory/parts", values, idem(key)));
  const form = new FormData();
  form.append("part", new Blob([JSON.stringify(values)], { type: "application/json" }));
  form.append("image", image, image.name);
  return unwrap(await api.post("/inventory/parts", form, { ...idem(key), timeout: 60000 }));
}

/** 부품 정보 수정 (PATCH /inventory/parts/{id}, ADMIN). 바꿀 항목만 보낸다. 예) { safetyStock: 30 } */
export async function updatePart(partId, values) {
  return unwrap(await api.patch(`/inventory/parts/${partId}`, values, { params: withScope() }));
}

/** 사용 중지 / 다시 사용 (POST /inventory/parts/{id}/deactivate | activate, ADMIN, 2026-12-01). 바뀐 부품을 돌려준다 */
export async function setPartActive(partId, active) {
  return unwrap(await api.post(`/inventory/parts/${partId}/${active ? "activate" : "deactivate"}`, undefined, { params: withScope() }));
}

/** 부품 하나 + 현재 수량 (GET /inventory/parts/{id}). 재고 변동 이력에서 부품을 눌러 상세 이력을 열 때 */
export async function getPart(partId, signal) {
  return unwrap(await api.get(`/inventory/parts/${partId}`, { params: withScope(), signal }));
}

/** 이미 있는 부품의 사진 넣기·바꾸기 (PUT /inventory/parts/{id}/image, ADMIN). 부품 하나에 1장이라 있으면 바뀐다 */
export async function uploadPartImage(partId, image) {
  const form = new FormData();
  form.append("image", image, image.name);
  return unwrap(await api.put(`/inventory/parts/${partId}/image`, form, { params: withScope(), timeout: 60000 }));
}

/** 부품 사진 (Blob). 사진이 없으면 404 */
export async function fetchPartImage(partId, signal) {
  const res = await api.get(`/inventory/parts/${partId}/image`, { params: withScope(), responseType: "blob", signal });
  return res.data;
}

/** 입고 (POST /inventory/receipts). ADMIN */
//   partRequestId: 승인된 부품 요청으로 입고할 때 그 요청 번호 (요청에 "입고 완료"가 남는다, 2026-12-03)
export async function receiveStock({ partId, quantity, note, partRequestId }, key) {
  return unwrap(await api.post("/inventory/receipts", { partId, quantity, note: note || undefined, operationKey: key, partRequestId: partRequestId || undefined }, idem(key)));
}

/** 반납 (POST /inventory/returns, D14). 그 사용을 기록한 본인만. 재고 +, 원장 STOCK_RETURN */
export async function returnUsage({ usageId, quantity, reason }, key) {
  return unwrap(await api.post("/inventory/returns", { usageId, quantity, reason: reason || undefined, operationKey: key }, idem(key)));
}

/** 재고 조정 (POST /inventory/adjustments, D14, ADMIN). quantityDelta 는 +/-, 사유 필수 */
export async function adjustStock({ partId, quantityDelta, reason }, key) {
  return unwrap(await api.post("/inventory/adjustments", { partId, quantityDelta, reason, operationKey: key }, idem(key)));
}

/** 지금 로그인한 회원 번호 ("내가 기록한 사용"에만 [반납] 버튼을 보이려고). 서버도 본인인지 다시 확인한다 */
export const currentMemberId = () => getSnapshot()?.user?.id ?? null;

/** 부품 사용 = 재고 차감 (POST /inventory/usages). ADMIN·배정된 TECHNICIAN, 작업 ASSIGNED·IN_PROGRESS 일 때만 (2026-12-07) */
export async function recordUsage({ workOrderId, partId, quantity }, key) {
  return unwrap(await api.post("/inventory/usages", { workOrderId, partId, quantity, operationKey: key }, idem(key)));
}

/**
 * 부품을 쓸 수 있는 작업지시 목록 (WorkOrder 서비스, 2026-12-07) — 부품 사용 등록 창의 작업지시 고르기
 *   mine=true(기술자) → GET /work-orders/my (나에게 배정된 것), false(관리자) → GET /work-orders (조직 전체)
 *   배정됨(ASSIGNED)·진행 중(IN_PROGRESS) 을 따로 물어 합친다 (서버가 상태를 하나씩만 거른다). 각각 최대 100건
 *   방문 시간 빠른 순 (방문 미정은 맨 뒤, 2026-12-09). 시간이 같으면 진행 중 먼저, 그다음 최근 번호 먼저
 */
export async function listUsableWorkOrders({ mine }, signal) {
  const order = { IN_PROGRESS: 0, ASSIGNED: 1 };
  const pages = await Promise.all(["IN_PROGRESS", "ASSIGNED"].map((status) =>
    orders.list(mine, withScope({ status, page: 0, size: 100 }), signal)));
  return pages.flatMap((p) => p?.content ?? [])
    // visitStartAt: 방문 예약 시작 (2026-12-09). 작업지시 목록 응답의 bookingSummary.startAt, 예약이 없으면 null
    .map((w) => ({ id: w.id, title: w.title, status: w.status, assignedTo: w.assignedTo, visitStartAt: w.bookingSummary?.startAt ?? null }))
    .sort((a, b) => visitTime(a) - visitTime(b) || order[a.status] - order[b.status] || b.id - a.id);
}
// 방문 시간 빠른 순 (2026-12-09). 방문 예약이 없으면(방문 미정) 맨 뒤
const visitTime = (w) => {
  const t = w.visitStartAt ? Date.parse(w.visitStartAt) : NaN;
  return Number.isNaN(t) ? Number.MAX_SAFE_INTEGER : t;
};

/**
 * 작업지시 목록 (WorkOrder, 2026-12-07) — 사용 내역 화면이 "작업 관리" 화면과 같은 작업지시를 보이도록
 *   mine=true(기술자) → GET /work-orders/my (내 배정 작업), false(관리자) → GET /work-orders (조직 전체 작업지시)
 *   100건씩 최대 5번 (상태 상관없이). 500건이 넘으면 truncated = true
 */
export async function listWorkOrders({ mine }, signal) {
  const items = [];
  let truncated = false;
  for (let page = 0; page < 5; page += 1) {
    const res = await orders.list(mine, withScope({ page, size: 100 }), signal);
    const rows = res?.content ?? [];
    items.push(...rows.map((w) => ({ id: w.id, title: w.title, status: w.status, assignedTo: w.assignedTo ?? null })));
    if (rows.length < 100) break;
    if (page === 4) truncated = true;
  }
  return { items, truncated };
}

/** 내 배정 작업 (기술자) */
export const listMyWorkOrders = (signal) => listWorkOrders({ mine: true }, signal);

/**
 * 여러 부품 한 번에 사용 (POST /inventory/usages/batch, 2026-12-07)
 *   items: [{ partId, quantity }] 최대 20개, 같은 부품 두 번 X. 한 트랜잭션: 전부 성공 또는 전부 실패
 *   실패하면 error.details.partId 에 문제 부품 번호 (재고 부족 · 비활성)
 *   결과: { workOrderId, operationKey, usages: [{ usageId, partId, quantity, remainingQuantity, ... }] }
 */
export async function recordUsageBatch({ workOrderId, items }, key) {
  return unwrap(await api.post("/inventory/usages/batch", { workOrderId, items, operationKey: key }, idem(key)));
}

/**
 * 작업별 부품 사용 내역 — ✅ GET /inventory/usages?workOrderId= (D12)
 * 화면에서 쓰는 이름으로 바꿔서 돌려준다
 * 처리자 이름: 서버가 Member 에 물어 usedByName 으로 채워 준다 (2026-12-15, 기술자도 이름이 보이게).
 *   못 받으면 "회원 #번호"
 */
export async function listUsages({ workOrderId } = {}, signal) {
  return (await listUsagesPage({ workOrderId, page: 0, size: 100 }, signal)).items;
}

/** 쪽 나누기 버전: { items, total } (화면 아래 쪽 번호에 total 을 쓴다) */
export async function listUsagesPage({ workOrderId, page = 0, size = 20 } = {}, signal) {
  const res = unwrap(await api.get("/inventory/usages", { params: withScope({ workOrderId: workOrderId || undefined, page, size }), signal }));
  return {
    total: res.totalElements,
    items: res.content.map((u) => ({
      usageId: u.usageId, workOrderId: u.workOrderId, workOrderTitle: "", partId: u.partId,
      partName: `${u.sku} · ${u.partName}`, quantity: u.quantity, status: u.status,
      memberName: u.usedByName || (u.usedBy ? `회원 #${u.usedBy}` : "—"), occurredAt: u.occurredAt,
      usedByName: u.usedByName ?? null,
      usedById: u.usedBy, returned: u.returnedQuantity ?? 0,           // D14 반납 합계
      returnable: u.quantity - (u.returnedQuantity ?? 0),               // 더 반납할 수 있는 수량
    })),
  };
}

/**
 * 재고 변동 이력(원장) — ✅ GET /inventory/movements?partId=&type= (D12, ADMIN)
 * partId 를 주면 그 부품 하나의 변동 이력만 (부품 목록에서 SKU·부품명을 눌렀을 때)
 * q(SKU·부품명 검색)는 서버가 거른다 (2026-11-30. 쪽을 나누면 화면에서 거를 수 없어서)
 */
export async function listMovements({ type = "ALL", q = "", partId } = {}, signal) {
  return (await listMovementsPage({ type, q, partId, page: 0, size: 100 }, signal)).items;
}

/** 쪽 나누기 버전: { items, total } */
/**
 * 날짜 칸 값("2026-12-07", 내 컴퓨터 기준)을 서버에 보낼 기간으로 (2026-12-07)
 *   from: 시작일 0시 (포함), to: 종료일 "다음 날" 0시 (미포함) → 종료일 하루 전체가 들어간다
 */
export function dateRangeToInstants(fromDate, toDate) {
  const start = (ymd) => new Date(`${ymd}T00:00:00`);
  const next = (ymd) => { const d = start(ymd); d.setDate(d.getDate() + 1); return d; };
  return {
    from: fromDate ? start(fromDate).toISOString() : undefined,
    to: toDate ? next(toDate).toISOString() : undefined,
  };
}

/** from·to: 기간 (ISO 시각, dateRangeToInstants 로 만든다). 없으면 전체 */
export async function listMovementsPage({ type = "ALL", q = "", partId, from, to, page = 0, size = 20 } = {}, signal) {
  // 원장 조회와 회원 이름 표를 동시에 받는다 (이름 표는 조직마다 처음 한 번만 실제로 요청)
  const [res, names] = await Promise.all([
    api.get("/inventory/movements", {
      params: withScope({ partId: partId ?? undefined, type: type === "ALL" ? undefined : type, q: q.trim() || undefined, from, to, page, size }), signal,
    }).then(unwrap),
    getMemberNames(),
  ]);
  return {
    total: res.totalElements,
    items: res.content.map((m) => ({
      movementId: m.movementId, partId: m.partId, partName: `${m.sku} · ${m.partName}`, type: m.movementType,
      sku: m.sku, name: m.partName, workOrderId: m.workOrderId ?? null, actorId: m.actorId ?? null, rawNote: m.note || "",   // CSV 내려받기용 (따로 칸)
      delta: m.quantityDelta, remaining: m.balanceAfter, actor: m.actorName || actorLabel(names, m.actorId),   // 서버가 채운 이름 먼저 (기술자도 보이게, 2026-12-15)
      note: m.note || (m.workOrderId ? `WO-${m.workOrderId}` : ""), occurredAt: m.occurredAt,
    })),
  };
}

/**
 * 재고 변동 이력 전부 (CSV 내려받기용, 2026-12-03). 지금 화면의 조건(구분·검색·부품) 그대로 모든 쪽을 받는다.
 *   서버는 한 번에 100건까지라 100건씩 차례로 받는다. 너무 많으면(max) 거기서 멈추고 잘렸다고 알려 준다.
 *   onProgress(받은 수, 전체 수): 화면에 "내려받는 중 120/350" 을 보여 주기 위해
 */
export async function listAllMovements({ type = "ALL", q = "", partId, from, to } = {}, { max = 10000, onProgress, signal } = {}) {
  const items = [];
  let total = 0;
  for (let page = 0; ; page += 1) {
    const res = await listMovementsPage({ type, q, partId, from, to, page, size: 100 }, signal);
    total = res.total;
    items.push(...res.items);
    onProgress?.(items.length, total);
    if (res.items.length < 100 || items.length >= total || items.length >= max) break;
  }
  return { items: items.slice(0, max), total, truncated: total > max };
}

// ---------------------------------------------------------------------------
// 부품 요청 — ✅ /inventory/part-requests (D12)
//   TECHNICIAN 은 서버가 자기 요청만 돌려주고, ADMIN 은 조직 전체를 받는다
// ---------------------------------------------------------------------------

// 서버 응답 → 화면 이름 (요청자 이름은 Member 소유라 아직 번호만)
// 승인 취소 (2026-12-07): 서버가 승인한 요청을 반려하면 사유 앞에 이 글자를 붙인다 (PartRequestService.APPROVAL_CANCEL_PREFIX)
const APPROVAL_CANCEL_PREFIX = "승인 취소: ";
const isApprovalCanceled = (r) => r.status === "REJECTED" && (r.rejectReason || "").startsWith(APPROVAL_CANCEL_PREFIX);

/** names: 회원 번호 → 이름 표 (getMemberNames). 없으면 "회원 #번호" */
const toRequestView = (r, names = new Map()) => ({
  requestId: r.requestId, requestType: r.requestType || "STOCK", partId: r.partId,   // REACTIVATE: 다시 사용 요청 (2026-12-02)
  partName: r.partId ? `${r.sku} · ${r.partName}` : r.partName,
  sku: r.sku, category: r.category, unit: r.unit, safetyStock: r.safetyStock, quantity: r.quantity,
  workOrderId: r.workOrderId,
  reason: [r.workOrderId && `WO-${r.workOrderId}`, r.reason].filter(Boolean).join(" · "),
  status: r.status, requester: actorLabel(names, r.requestedBy),
  // 승인 취소면 배지를 "승인 취소" 로, 사유는 앞 글자를 떼고 보여 준다
  approvalCanceled: isApprovalCanceled(r),
  displayStatus: isApprovalCanceled(r) ? "APPROVAL_CANCELED" : r.status,
  rejectReason: isApprovalCanceled(r) ? r.rejectReason.slice(APPROVAL_CANCEL_PREFIX.length) : r.rejectReason,
  requestedAt: r.requestedAt, decidedAt: r.decidedAt, receivedAt: r.receivedAt || null,   // receivedAt: 이 요청으로 입고한 시각
  receivedQuantity: r.receivedQuantity ?? null,   // 실제 입고 수량 (요청 수량과 다를 수 있다, 2026-12-07)
  images: r.images || [],   // 첨부 사진 정보 (내용은 fetchPartRequestImage 로 따로)
});

export async function listPartRequests({ status = "ALL" } = {}, signal) {
  return (await listPartRequestsPage({ status, page: 0, size: 100 }, signal)).items;
}

/** 쪽 나누기 버전: { items, total } */
export async function listPartRequestsPage({ status = "ALL", page = 0, size = 20 } = {}, signal) {
  // 요청 목록과 회원 이름 표를 동시에 받는다 (처리자 이름과 같은 방법, 2026-12-11)
  const [res, names] = await Promise.all([
    api.get("/inventory/part-requests", { params: withScope({ status: status === "ALL" ? undefined : status, page, size }), signal }).then(unwrap),
    getMemberNames(),
  ]);
  return { total: res.totalElements, items: res.content.map((r) => toRequestView(r, names)) };
}

/** sku·category·unit·safetyStock: 목록에 없는 새 부품일 때 기술자가 적는 정보 (관리자가 등록할 때 미리 채워짐)
 *  등록된 부품이면 safetyStock 은 "안전 재고 변경 제안" (바꿨을 때만 보낸다) */
export async function createPartRequest({ partId = null, partName, sku, category, unit, safetyStock, quantity, workOrderId, reason, images = [] }) {
  // 등록된 부품이면 partId 만 보내도 서버가 부품 정보로 채운다
  // 등록된 부품: safetyStock·category 는 바꿨을 때만 (변경 제안). quantity 0 = 정보 변경만 요청 (2026-12-04)
  const body = partId ? { partId, safetyStock, category, quantity, workOrderId, reason } : { partName, sku, category, unit, safetyStock, quantity, workOrderId, reason };
  if (!images.length) {
    return toRequestView(unwrap(await api.post("/inventory/part-requests", body, { params: withScope() })));
  }
  // 사진이 있으면 multipart: request = 본문 JSON(형식 application/json), images = 사진들
  const form = new FormData();
  form.append("request", new Blob([JSON.stringify(body)], { type: "application/json" }));
  images.forEach((f) => form.append("images", f, f.name));
  return toRequestView(unwrap(await api.post("/inventory/part-requests", form, { params: withScope(), timeout: 60000 })));
}

/** 다시 사용 요청 (POST /inventory/part-requests/reactivations, 2026-12-02). 관리자가 승인하면 부품이 다시 사용 중이 된다 */
export async function requestReactivation(partId, reason) {
  return toRequestView(unwrap(await api.post("/inventory/part-requests/reactivations", { partId, reason: reason || undefined }, { params: withScope() })));
}

/** 첨부 사진 한 장 (Blob). img 태그는 로그인 토큰을 못 붙여서 이렇게 받아 쓴다 */
export async function fetchPartRequestImage(requestId, imageId, signal) {
  const res = await api.get(`/inventory/part-requests/${requestId}/images/${imageId}`, { params: withScope(), responseType: "blob", signal });
  return res.data;
}

/**
 * 부품 요청 승인·반려 (ADMIN). 승인은 "기록만" 한다 — 재고는 바뀌지 않는다.
 * 실제 수량 증가는 관리자가 따로 입고(POST /inventory/receipts)로 등록한다 (원장에는 실제로 들어온 수량만).
 */
export async function decidePartRequest(requestId, { approve, rejectReason }) {
  const url = `/inventory/part-requests/${requestId}/${approve ? "approve" : "reject"}`;
  return toRequestView(unwrap(await api.post(url, approve ? undefined : { rejectReason }, { params: withScope() })));
}

// ---------------------------------------------------------------------------
// 오류 → 화면 문구 (docs/04 오류 코드)
// ---------------------------------------------------------------------------
const MESSAGES = {
  UNAUTHENTICATED: "로그인이 필요합니다.",
  ORG_ACCESS_DENIED: "이 기능을 사용할 권한이 없습니다.",
  RESOURCE_NOT_FOUND: "대상을 찾을 수 없습니다.",
  DUPLICATE_SKU: "이미 등록된 SKU 입니다.",
  PART_INACTIVE: "사용 중지된 부품입니다. 입고·사용·요청할 수 없습니다.",
  INSUFFICIENT_STOCK: "재고가 부족합니다.",
  IDEMPOTENCY_KEY_REUSE: "같은 요청 키가 다른 내용으로 사용되었습니다. 새로 시도해 주세요.",
  WORK_ORDER_NOT_IN_PROGRESS: "배정되었거나 진행 중인 작업에만 부품을 사용할 수 있습니다.",
  DEPENDENCY_UNAVAILABLE: "작업 정보를 확인할 수 없어 처리하지 않았습니다. 잠시 후 다시 시도해 주세요.",
  INVALID_INPUT: "입력값을 확인해 주세요.",
  INVALID_STATE_TRANSITION: "이미 처리된 요청입니다.",
  RETURN_QUANTITY_EXCEEDED: "사용한 수량보다 많이 반납할 수 없습니다.",
};
export function inventoryErrorMessage(error) {
  const status = error?.response?.status;
  const code = error?.response?.data?.error?.code;
  const serverMessage = error?.response?.data?.error?.message;
  if (status === 413) return "사진 용량이 너무 큽니다. 다른 사진을 골라 주세요.";
  // 415: 서버가 multipart(사진 첨부)를 모른다 = 사진 기능 이전 버전의 inventory 가 실행 중
  // 405: 서버가 이 주소의 방식(PUT 등)을 모른다 = 그 기능이 생기기 전 코드로 inventory 가 실행 중
  if (status === 405) return "서버가 이 기능을 아직 모릅니다. inventory 서비스를 최신 코드로 다시 실행해 주세요.";
  if (status === 415) return "서버가 사진 첨부를 지원하지 않습니다. inventory 서비스를 최신 코드로 다시 실행해 주세요.";
  // 입력 오류는 서버가 이유를 적어 주면 그 문장을 보여 준다 (예: 사진 형식). 기본 문구면 아래 MESSAGES 사용
  if (code === "INVALID_INPUT" && serverMessage && !serverMessage.startsWith("입력값")) return serverMessage;
  // 상태 오류는 서버가 이유를 적어 준다 (예: "이미 다시 사용 요청을 보냈습니다")
  if (code === "INVALID_STATE_TRANSITION" && serverMessage) return serverMessage;
  return MESSAGES[code] || error?.response?.data?.error?.message || "요청을 처리하지 못했습니다.";
}
