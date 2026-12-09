import { useOrganization } from "../../member/OrganizationProvider";
import { usageCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import { currentMemberId, listUsagesPage, listWorkOrders } from "../inventoryApi";
import { Pagination, Pills, Table, downloadCsv, formatDateTime, formatTime } from "../inventoryUi";
import { useMemberNames } from "../inventoryMembers";
import { State } from "../../workorder/components/State";       // 작업 관리 화면과 같은 상태 배지·이름 (작업 중, 배정 완료 …)
import { labels as WORK_ORDER_STATUS } from "../../workorder/utils/constants";
import ReturnModal, { canReturn } from "./ReturnModal";
import useLoad from "./useLoad";

// 작업지시 목록 한 쪽 개수: 관리자·기술자 모두 10개 (2026-12-07)
const PER_PAGE = 10;
// 작업지시로 묶으려면 사용 기록을 화면에 모아야 한다. 100건씩 최대 5번 = 최근 500건까지 (서버 size 최대 100)
const FETCH_SIZE = 100;
const FETCH_MAX_PAGES = 5;

/** 최근 사용 기록을 최대 500건 모은다. 500건이 넘으면 truncated = true */
async function loadRecentUsages(signal) {
  const items = [];
  let total = 0;
  for (let page = 0; page < FETCH_MAX_PAGES; page += 1) {
    const res = await listUsagesPage({ page, size: FETCH_SIZE }, signal);
    total = res.total;
    items.push(...res.items);
    if (items.length >= total || res.items.length < FETCH_SIZE) break;
  }
  return { items, truncated: items.length < total };
}

/** 내 컴퓨터 기준 날짜 "2026-12-07" (날짜 칸 값과 비교용) */
const localDate = (iso) => {
  const d = new Date(iso);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
};

// 상태 보기 (작업 관리 화면과 같은 이름). 정렬도 이 순서 (할 일이 위로). [오늘 사용] 은 기술자만
const STATUS_TABS = [
  { value: "ALL", label: "전체" },
  { value: "IN_PROGRESS", label: "작업 중" },
  { value: "ASSIGNED", label: "배정 완료" },
  { value: "COMPLETED", label: "완료" },
];
const TECH_TABS = [...STATUS_TABS, { value: "TODAY", label: "오늘 사용" }];
// 관리자는 접수(아직 배정 전) 도 본다. 반려·취소는 [전체] 에서만
const ADMIN_TABS = [...STATUS_TABS.slice(0, 3), { value: "REPORTED", label: "접수" }, STATUS_TABS[3]];
const STATUS_ORDER = { IN_PROGRESS: 0, ASSIGNED: 1, REPORTED: 2, COMPLETED: 3, REJECTED: 4, CANCELLED: 5 };

/**
 * 작업지시 목록(WorkOrder) 에 부품 사용 합계(Inventory) 를 붙인다 (2026-12-07 A안, "작업 관리" 화면과 같은 목록)
 *   기술자: 내 배정 작업 / 관리자: 조직 전체 작업지시
 *   부품을 안 쓴 작업지시도 나온다 (hasUsage = false, 수량은 "-")
 */
function mergeWorkOrders(myOrders, groups) {
  const byId = new Map(groups.map((g) => [g.workOrderId, g]));
  return myOrders.map((w) => {
    const g = byId.get(w.id);
    return {
      workOrderId: w.id, title: w.title, status: w.status, assignedTo: w.assignedTo, hasUsage: !!g,
      usages: g?.usages || [], partCount: g?.partCount || 0, used: g?.used || 0, returned: g?.returned || 0,
      lastAt: g?.lastAt || null, memberIds: g?.memberIds || [], canReturnAny: g?.canReturnAny || false,
    };
  }).sort((a, b) => (STATUS_ORDER[a.status] ?? 9) - (STATUS_ORDER[b.status] ?? 9) || b.workOrderId - a.workOrderId);
}

/** 사용 기록을 작업지시별로 묶는다. 가장 최근에 쓴 작업지시가 위로 */
function groupByWorkOrder(usages) {
  const map = new Map();
  for (const u of usages) {
    const g = map.get(u.workOrderId) || { workOrderId: u.workOrderId, usages: [], lastAt: u.occurredAt };
    g.usages.push(u);
    if (new Date(u.occurredAt) > new Date(g.lastAt)) g.lastAt = u.occurredAt;
    map.set(u.workOrderId, g);
  }
  return [...map.values()]
    .map((g) => ({
      ...g,
      partCount: new Set(g.usages.map((u) => u.partId)).size,   // 부품 종류 수 (같은 부품을 두 번 써도 1종)
      used: g.usages.reduce((n, u) => n + u.quantity, 0),
      returned: g.usages.reduce((n, u) => n + u.returned, 0),
      memberIds: [...new Set(g.usages.map((u) => u.usedById).filter((id) => id != null))],
      canReturnAny: g.usages.some(canReturn),
    }))
    .sort((a, b) => new Date(b.lastAt) - new Date(a.lastAt));
}

/**
 * 작업지시별 부품 사용 (2026-12-07) — 기술자 "사용 내역" 탭과 관리자 "작업별 부품 사용" 탭이 함께 쓴다.
 *
 *   목록 : 작업지시별 한 줄. 10개씩 쪽
 *          ✅ GET /inventory/usages (최근 500건까지 모아서 화면에서 묶는다. 서버에 묶어 주는 API 는 아직 없음 → 2단계)
 *          작업지시 목록은 WorkOrder 에서, 수량은 Inventory 에서 가져와 번호로 붙인다 (2026-12-07 A안, "작업 관리" 와 같은 목록)
 *          부품을 안 쓴 작업도 나온다 ("-")
 *          기술자: ✅ GET /work-orders/my (내 배정 작업) — 작업지시(제목) · 상태 · 부품 종류 · 가져간 · 반납 · 실사용 · 마지막 등록
 *                  [전체] [작업 중] [배정 완료] [완료] [오늘 사용]
 *          관리자: ✅ GET /work-orders (조직 전체) — 위에 배정 기사 칸 추가. 한 쪽 10개 (기술자도 10개)
 *          좁은 화면(768px 미만)에서는 관리자·기술자 모두 아코디언: 작업지시·상태만 보이고 눌러서 나머지 (GroupAccordion)
 *                  [전체] [접수] [작업 중] [배정 완료] [완료] + 부품 쓴 작업만 + 날짜 칸(부품 등록일) + 배정 기사 고르기 + CSV
 *          기간·기사로 거를 때는 "그 조건의 사용이 한 번이라도 있는 작업지시"를 남기고, 수량은 그 작업지시 전체 합계
 *   상세 : 작업지시를 누르면 그 작업지시에서 쓴 부품 전부
 *          ✅ GET /inventory/usages?workOrderId= (그 작업지시 것만 서버가 걸러 준다 → 500건 제한과 상관없이 전부)
 *          기술자: 내가 기록한 것만 [반납] (D14) / 관리자: 반납하지 않는다 (2026-12-07 결정), 기사 이름 · [CSV 내려받기]
 *
 *   admin    : 관리자 화면이면 true
 *   prefill  : 처음 보기. { usageFilter: "TODAY" } (기술자 "오늘 사용 작업" 카드에서 넘어올 때)
 *   reloadKey: 바뀌면 다시 불러온다 (부모 화면에서 부품 사용을 등록했을 때)
 *   actions  : 목록 머리 오른쪽에 둘 버튼 (관리자 [+ 부품 사용 등록])
 */
export default function WorkOrderUsageBoard({ admin = false, prefill, reloadKey, actions }) {
  const scope=useOrganization();
  const caps=usageCapabilities(scope);
  const showOrders=caps.workOrders;
  const showNames=admin && scope.adminKind==="OWNER";
  const [filter, setFilter] = useState(prefill?.usageFilter === "TODAY" ? "TODAY" : "ALL");   // 기술자 상태 보기
  const [from, setFrom] = useState("");                    // 관리자 기간 (빈 값 = 제한 없음)
  const [to, setTo] = useState("");
  const [memberId, setMemberId] = useState("");            // 관리자 기사 고르기
  const [q, setQ] = useState("");                          // 작업지시 번호 찾기
  const [page, setPage] = useState(0);
  const [openWorkOrderId, setOpenWorkOrderId] = useState(null);   // 상세로 연 작업지시
  const [returning, setReturning] = useState(null);        // 반납할 사용 기록 (기술자만)
  const [notice, setNotice] = useState("");
  const recent = useLoad((signal) => caps.read ? loadRecentUsages(signal) : Promise.resolve({items:[]}), [notice, reloadKey,caps.read]);
  // 작업지시 목록 (WorkOrder): 기술자 = 내 배정 작업, 관리자 = 조직 전체
  const myOrders = useLoad((signal) => showOrders ? listWorkOrders({ mine: !admin }, signal) : Promise.resolve({items:[]}), [admin, reloadKey,showOrders]);
  const [onlyUsed, setOnlyUsed] = useState(false);          // 관리자: 부품 쓴 작업만
  const members = useMemberNames(showNames);                    // 관리자만 이름을 가져온다 (Member 조직 구성원 조회)
  const nameOf = (id) => members.names.get(Number(id)) || `회원 #${id}`;

  const today = localDate(new Date().toISOString());
  const inPeriod = (u) => (!from || localDate(u.occurredAt) >= from) && (!to || localDate(u.occurredAt) <= to);
  const allGroups = groupByWorkOrder(recent.data?.items || []);
  const groups = admin
    ? (showOrders ? mergeWorkOrders(myOrders.data?.items || [], allGroups) : allGroups.map(g=>({...g,hasUsage:true})))
      .filter((g) => filter === "ALL" || g.status === filter)
      .filter((g) => !onlyUsed || g.hasUsage)
      // 기간을 고르면 "그 기간에 부품을 등록한 작업" 만 (부품 안 쓴 작업은 빠진다)
      .filter((g) => (!from && !to) || g.usages.some(inPeriod))
      .filter((g) => !memberId || String(g.assignedTo) === memberId)
      .filter((g) => !q.trim() || String(g.workOrderId).includes(q.trim()) || (g.title || "").includes(q.trim()))
    : mergeWorkOrders(myOrders.data?.items || [], allGroups)
      .filter((g) => (filter === "ALL" ? true
        // 오늘 사용 = 오늘 내가 부품을 등록한 작업 (부품 사용 탭 "오늘 사용 작업" 카드와 같은 기준)
        : filter === "TODAY" ? g.usages.some((u) => localDate(u.occurredAt) === today && String(u.usedById) === String(currentMemberId()))
        : g.status === filter))
      // 기술자는 번호나 제목으로 찾는다
      .filter((g) => !q.trim() || String(g.workOrderId).includes(q.trim()) || (g.title || "").includes(q.trim()));
  const loading = recent.loading || myOrders.loading;
  const loadError = recent.error || myOrders.error;
  const openGroup = groups.find((g) => g.workOrderId === openWorkOrderId)
    || (myOrders.data?.items || []).map((w) => ({ workOrderId: w.id, title: w.title, status: w.status })).find((g) => g.workOrderId === openWorkOrderId);
  // 반납·검색으로 목록이 줄어 지금 쪽이 비면 마지막 쪽
  const perPage = PER_PAGE;
  const shownPage = Math.min(page, Math.max(0, Math.ceil(groups.length / perPage) - 1));
  const pageGroups = groups.slice(shownPage * perPage, (shownPage + 1) * perPage);
  const [openIds, setOpenIds] = useState(() => new Set());   // 좁은 화면에서 펼친 작업지시
  // 기사 고르기 목록: 작업지시에 배정된 기사만
  const memberOptions = [...new Set((myOrders.data?.items || []).map((w) => w.assignedTo).filter((id) => id != null))]
    .map((id) => ({ id: String(id), name: nameOf(id) }))
    .sort((a, b) => a.name.localeCompare(b.name, "ko"));
  // 기사 칸 = 배정 기사 (작업 관리 화면과 같은 기준). 부품을 등록한 사람은 상세에서 줄마다 보인다
  const memberLabel = (g) => (g.assignedTo != null ? nameOf(g.assignedTo) : <span className="text-fixops-muted">미배정</span>);
  const resetPage = (fn) => (v) => { fn(v); setPage(0); };

  const onReturned = (r, qty) => { setReturning(null); setNotice(`${qty}개를 반납했습니다. 현재 재고 ${r.remainingQuantity}`); };

  function exportCsv() {
    const headers = ["작업지시", "제목", "상태", "배정 기사", "부품 종류", "가져간 수량", "반납 수량", "실사용 수량", "마지막 등록"];
    const rows = groups.map((g) => [`WO-${g.workOrderId}`, g.title, WORK_ORDER_STATUS[g.status] || g.status,
      g.assignedTo != null ? nameOf(g.assignedTo) : "", g.partCount, g.used, g.returned, g.used - g.returned,
      g.lastAt ? formatDateTime(g.lastAt) : ""]);
    const stamp = formatDateTime(new Date().toISOString()).replace(/[-: ]/g, "").slice(0, 12);
    const period = from || to ? `_${from || "처음"}~${to || "오늘"}` : "";
    downloadCsv(`작업별부품사용_${stamp}${period}.csv`, headers, rows);
  }

  const dash = <span className="text-fixops-muted">-</span>;
  const groupColumns = [
    { key: "workOrderId", label: "작업지시", render: (g) => (
      <button type="button" onClick={() => setOpenWorkOrderId(g.workOrderId)} className="text-left hover:underline">
        <span className="font-semibold text-fixops-primary">WO-{g.workOrderId}</span>
        {g.title && <span className="block max-w-[260px] truncate text-[12px] font-normal text-fixops-muted">{g.title}</span>}
      </button>
    ) },
    { key: "status", label: "상태", render: (g) => g.status ? <State value={g.status} /> : "—" },
    ...(admin ? [{ key: "members", label: "배정 기사", render: memberLabel }] : []),
    // 부품 종류는 "종", 수량은 "개" — 단위를 나눠서 헷갈리지 않게. 부품을 안 쓴 작업(기술자)은 "-"
    { key: "partCount", label: "부품 종류", render: (g) => (g.partCount ? `${g.partCount}종` : dash) },
    // 가져간 = 사용 등록한 수량(창고에서 꺼낸 것), 반납 = 되돌린 수량, 실사용 = 가져간 - 반납 (실제로 쓴 것)
    // "요청" 은 [부품 요청] 탭과 헷갈려서 쓰지 않는다
    { key: "taken", label: "가져간 수량", render: (g) => (g.used ? `${g.used}개` : dash) },
    { key: "returned", label: "반납 수량", render: (g) => (g.returned > 0 ? `${g.returned}개` : dash) },
    { key: "net", label: "실사용 수량", render: (g) => (g.used ? <b>{g.used - g.returned}개</b> : dash) },
    { key: "lastAt", label: "마지막 등록", render: (g) => (g.lastAt ? formatTime(g.lastAt) : dash) },
    { key: "actions", label: "", className: "text-right", render: (g) => (
      <Button variant="secondary" size="sm" onClick={() => setOpenWorkOrderId(g.workOrderId)}>
        부품 보기{!admin && g.canReturnAny ? " · 반납 가능" : ""}
      </Button>
    ) },
  ];

  const emptyText = q ? "찾는 작업지시가 없습니다."
    : admin ? ((from || to || memberId || onlyUsed || filter !== "ALL") ? "조건에 맞는 작업지시가 없습니다." : "작업지시가 없습니다.")
    : filter === "TODAY" ? "오늘 부품을 쓴 작업지시가 없습니다."
    : filter === "ALL" ? "나에게 배정된 작업지시가 없습니다." : "이 상태의 작업지시가 없습니다.";
  const inputClass = "h-10 rounded-[9px] bg-fixops-background px-3 text-[13px] outline-none focus:ring-2 focus:ring-blue-100";

  return (
    <>
      {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
      {openWorkOrderId != null ? (
        <WorkOrderUsages key={`${openWorkOrderId}-${notice}-${reloadKey}`} workOrderId={openWorkOrderId} admin={admin} nameOf={nameOf}
          title={openGroup?.title} status={openGroup?.status}
          onBack={() => setOpenWorkOrderId(null)} onReturn={setReturning} />
      ) : (
        <Card className="mb-5 p-6">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-[16px] font-bold">{admin ? "작업별 부품 사용" : "사용 내역"} <span className="text-[13px] font-normal text-fixops-muted">{admin ? (showOrders ? "전체 작업지시" : "사용 기록 기준") : "내 배정 작업"}</span></h2>
            <div className="flex flex-wrap items-center gap-2 sm:gap-3">
              <input value={q} onChange={(e) => resetPage(setQ)(e.target.value)}
                placeholder="⌕ 번호·제목" aria-label="작업지시 찾기" className={`${inputClass} w-full px-4 sm:w-[180px]`} />
              {actions}
            </div>
          </div>
          <div className="mb-4 flex flex-wrap items-center gap-3">
            <Pills value={filter} onChange={resetPage(setFilter)} options={admin ? (showOrders ? ADMIN_TABS : ADMIN_TABS.filter(t=>t.value==="ALL")) : TECH_TABS} />
            {admin && showOrders && (
              <label className="flex items-center gap-2 text-[13px] text-fixops-muted">
                <input type="checkbox" checked={onlyUsed} onChange={(e) => resetPage(setOnlyUsed)(e.target.checked)} className="h-4 w-4" />
                부품 쓴 작업만
              </label>
            )}
          </div>

          {admin && (
            // 관리자: 기간(날짜 직접 고르기) · 기사 · CSV
            <div className="mb-4 flex flex-wrap items-end gap-3 rounded-xl bg-fixops-background/60 p-3">
              <label className="grid gap-1 text-[12px] font-semibold text-fixops-muted">
                부품 등록 시작일
                <input type="date" value={from} max={to || undefined} onChange={(e) => resetPage(setFrom)(e.target.value)} className={`${inputClass} bg-white`} />
              </label>
              <span className="pb-2 text-fixops-muted">~</span>
              <label className="grid gap-1 text-[12px] font-semibold text-fixops-muted">
                부품 등록 종료일
                <input type="date" value={to} min={from || undefined} onChange={(e) => resetPage(setTo)(e.target.value)} className={`${inputClass} bg-white`} />
              </label>
              {showOrders && <div className="w-full min-w-[160px] sm:w-[200px]">
                <Field label="배정 기사" as="select" value={memberId} onChange={(e) => resetPage(setMemberId)(e.target.value)}>
                  <option value="">전체 기사</option>
                  {memberOptions.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                </Field>
              </div>}
              {(from || to || memberId) && (
                <Button variant="secondary" size="sm" onClick={() => { setFrom(""); setTo(""); setMemberId(""); setPage(0); }}>조건 지우기</Button>
              )}
              <Button variant="secondary" size="sm" className="ml-auto" disabled={groups.length === 0} onClick={exportCsv}>
                CSV 내려받기{groups.length ? ` (${groups.length}건)` : ""}
              </Button>
            </div>
          )}

          {loadError && <Alert tone="error">{loadError}</Alert>}
          {admin && members.error && <p className="mb-2 text-[12px] text-fixops-muted">기사 이름을 불러오지 못해 번호로 보여 줍니다.</p>}
          {loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
            : (<>
              {/* PC·태블릿: 표 */}
              <div className="hidden md:block">
                <Table columns={groupColumns} rows={pageGroups} rowKey={(g) => g.workOrderId} empty={emptyText} />
              </div>
              {/* 좁은 화면(768px 미만): 아코디언 — 작업지시·상태만, 눌러서 나머지 (관리자·기술자 공통) */}
              <div className="md:hidden">
                <GroupAccordion groups={pageGroups} openIds={openIds} setOpenIds={setOpenIds} empty={emptyText}
                  admin={admin} memberLabel={memberLabel} onOpen={setOpenWorkOrderId} />
              </div>
            </>)}
          {!loading && <Pagination page={shownPage} size={perPage} total={groups.length} onChange={setPage} />}
          <p className="mt-4 border-t border-fixops-border pt-4 text-[12px] text-fixops-muted">
            {admin ? "작업지시를 누르면 그 작업에서 쓴 부품과 부품을 등록한 기사를 봅니다."
              : "작업지시를 누르면 그 작업에서 쓴 부품을 보고, 쓰지 않은 부품을 반납할 수 있습니다."}
            {recent.data?.truncated && " (수량은 최근 사용 500건까지 합칩니다. 정확한 수량은 작업지시를 눌러 확인하세요)"}
            {myOrders.data?.truncated && " (작업지시는 최근 500건까지 보여 줍니다)"}
          </p>
        </Card>
      )}

      {caps.returnOwn && returning && <ReturnModal usage={returning} onClose={() => setReturning(null)} onDone={onReturned} />}
    </>
  );
}

/**
 * 좁은 화면용 아코디언 (2026-12-07, 재고 변동 이력과 같은 방식) — 관리자 작업별 부품 사용 · 기술자 사용 내역 공통
 *   접힌 줄 : [▸] WO-번호 · 제목 · 상태 배지
 *   펼친 줄 : (관리자: 배정 기사) · 부품 종류 · 가져간 · 반납 · 실사용 · 마지막 등록 + [부품 보기] (기술자: 반납 가능 표시)
 *   여러 줄을 함께 펼칠 수 있다. [모두 펼치기] / [모두 접기]. 쪽을 넘겨도 펼친 줄은 기억 (작업지시 번호로)
 */
function GroupAccordion({ groups, openIds, setOpenIds, empty, admin, memberLabel, onOpen }) {
  if (groups.length === 0) return <p className="px-2 py-10 text-center text-[13px] text-fixops-muted">{empty}</p>;
  const toggle = (id) => setOpenIds((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; });
  const allOpen = groups.every((g) => openIds.has(g.workOrderId));
  const setAll = (open) => setOpenIds((s) => {
    const n = new Set(s);
    groups.forEach((g) => (open ? n.add(g.workOrderId) : n.delete(g.workOrderId)));
    return n;
  });
  const dash = <span className="text-fixops-muted">-</span>;

  return (
    <div>
      <div className="flex items-center justify-between pb-2 text-[12px] text-fixops-muted">
        <span>작업지시 · 상태 (눌러서 자세히)</span>
        <button type="button" onClick={() => setAll(!allOpen)} className="font-semibold text-fixops-primary hover:underline">
          {allOpen ? "모두 접기" : "모두 펼치기"}
        </button>
      </div>
      <ul className="divide-y divide-fixops-border border-t border-fixops-border">
        {groups.map((g) => {
          const open = openIds.has(g.workOrderId);
          const detailId = `wo-usage-${g.workOrderId}`;
          return (
            <li key={g.workOrderId} className={open ? "bg-fixops-background/60" : ""}>
              <button type="button" onClick={() => toggle(g.workOrderId)} aria-expanded={open} aria-controls={detailId}
                className="flex w-full items-center gap-2 px-2 py-3 text-left">
                <span className={`inline-block w-3 shrink-0 text-fixops-muted transition-transform ${open ? "rotate-90" : ""}`} aria-hidden="true">▸</span>
                <span className="min-w-0 flex-1">
                  <span className="block text-[13px] font-semibold text-fixops-primary">WO-{g.workOrderId}</span>
                  {g.title && <span className="block truncate text-[12px] text-fixops-muted">{g.title}</span>}
                </span>
                <State value={g.status} />
              </button>
              {open && (
                <div id={detailId} className="px-2 pb-4 pl-7">
                  <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1.5 text-[13px]">
                    {admin && (<><dt className="text-fixops-muted">배정 기사</dt><dd>{memberLabel(g)}</dd></>)}
                    <dt className="text-fixops-muted">부품 종류</dt><dd>{g.partCount ? `${g.partCount}종` : dash}</dd>
                    <dt className="text-fixops-muted">가져간 수량</dt><dd>{g.used ? `${g.used}개` : dash}</dd>
                    <dt className="text-fixops-muted">반납 수량</dt><dd>{g.returned > 0 ? `${g.returned}개` : dash}</dd>
                    <dt className="text-fixops-muted">실사용 수량</dt><dd>{g.used ? <b>{g.used - g.returned}개</b> : dash}</dd>
                    <dt className="text-fixops-muted">마지막 등록</dt><dd>{g.lastAt ? formatTime(g.lastAt) : dash}</dd>
                  </dl>
                  <Button variant="secondary" size="sm" className="mt-3" onClick={() => onOpen(g.workOrderId)}>
                    부품 보기{!admin && g.canReturnAny ? " · 반납 가능" : ""}
                  </Button>
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/**
 * 작업지시 하나의 사용 부품 (상세). 서버가 그 작업지시 것만 걸러 준다 (최대 100건)
 * 위: [← 목록으로] · WO 번호 · 요약 / 아래: 부품별 가져간 · 반납 · 실사용 · (관리자: 기사) · 등록 시각 · (기술자: [반납])
 */
function WorkOrderUsages({ workOrderId, title, status, admin, nameOf, onBack, onReturn }) {
  const usages = useLoad((signal) => listUsagesPage({ workOrderId, page: 0, size: 100 }, signal), [workOrderId]);
  const items = usages.data?.items || [];
  const used = items.reduce((n, u) => n + u.quantity, 0);
  const returned = items.reduce((n, u) => n + u.returned, 0);

  // 관리자 상세 CSV (2026-12-07): 이 작업지시에서 쓴 부품 줄 그대로. 맨 앞 칸에 작업지시·제목·상태를 반복해서
  //   여러 파일을 엑셀에서 합쳐도 어느 작업 것인지 알 수 있게
  function exportCsv() {
    const headers = ["작업지시", "제목", "상태", "SKU", "부품명", "가져간 수량", "반납 수량", "실사용 수량", "등록 기사", "등록 시각"];
    const rows = items.map((u) => {
      const [sku, ...rest] = u.partName.split(" · ");
      return [`WO-${workOrderId}`, title || "", WORK_ORDER_STATUS[status] || status || "", sku, rest.join(" · "),
        u.quantity, u.returned, u.quantity - u.returned, u.usedById != null ? nameOf(u.usedById) : "", formatDateTime(u.occurredAt)];
    });
    const stamp = formatDateTime(new Date().toISOString()).replace(/[-: ]/g, "").slice(0, 12);
    downloadCsv(`작업별부품사용_WO-${workOrderId}_${stamp}.csv`, headers, rows);
  }

  const columns = [
    { key: "partName", label: "부품", className: "font-semibold" },
    { key: "taken", label: "가져간", render: (u) => `${u.quantity}개` },
    { key: "returned", label: "반납", render: (u) => (u.returned > 0 ? `${u.returned}개` : <span className="text-fixops-muted">-</span>) },
    { key: "net", label: "실사용", render: (u) => <b>{u.quantity - u.returned}개</b> },
    ...(admin ? [{ key: "member", label: "등록 기사", render: (u) => (u.usedById != null ? nameOf(u.usedById) : "—") }] : []),
    { key: "occurredAt", label: "등록 시각", render: (u) => formatTime(u.occurredAt) },
    ...(admin ? [] : [{ key: "actions", label: "", className: "text-right", render: (u) => canReturn(u)
      ? <Button variant="secondary" size="sm" onClick={() => onReturn(u)}>반납</Button> : null }]),
  ];

  return (
    <Card className="mb-5 p-6">
      <button type="button" onClick={onBack} className="mb-3 text-[13px] font-semibold text-fixops-primary hover:underline">← 목록으로</button>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
        <div className="min-w-0">
          <h2 className="flex flex-wrap items-center gap-2 text-[18px] font-bold">
            WO-{workOrderId} <span className="text-[14px] font-normal text-fixops-muted">사용 부품</span>
            {status && <State value={status} />}
          </h2>
          {title && <p className="mt-1 truncate text-[13px] text-fixops-muted">{title}</p>}
        </div>
        {!usages.loading && items.length > 0 && (
          <div className="flex flex-wrap items-center gap-3">
            <p className="text-[13px] text-fixops-muted">
              부품 <b className="text-fixops-text">{new Set(items.map((u) => u.partId)).size}</b>종 · 가져간 <b className="text-fixops-text">{used}</b>개
              {returned > 0 && <> · 반납 <b className="text-fixops-text">{returned}</b>개</>} · 실사용 <b className="text-fixops-text">{used - returned}</b>개
            </p>
            {admin && <Button variant="secondary" size="sm" onClick={exportCsv}>CSV 내려받기 ({items.length}건)</Button>}
          </div>
        )}
      </div>
      {usages.error && <Alert tone="error">{usages.error}</Alert>}
      {usages.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
        : <Table columns={columns} rows={items} rowKey={(u) => u.usageId} empty="이 작업지시에서 쓴 부품이 없습니다." />}
      <p className="mt-4 border-t border-fixops-border pt-4 text-[12px] text-fixops-muted">
        {admin ? "반납은 그 사용을 기록한 기사가 합니다."
          : "쓰지 않은 부품은 [반납] 으로 재고에 되돌립니다. 반납은 그 사용을 기록한 사람만 할 수 있습니다."}
      </p>
    </Card>
  );
}
