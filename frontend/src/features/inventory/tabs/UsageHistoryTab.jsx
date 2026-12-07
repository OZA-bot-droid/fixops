import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listUsagesPage } from "../inventoryApi";
import { Pagination, Pills, Table, formatTime } from "../inventoryUi";
import ReturnModal, { UsedQuantity, canReturn } from "./ReturnModal";
import useLoad from "./useLoad";

// 작업지시 목록은 한 쪽에 5개
const GROUPS_PER_PAGE = 5;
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
      canReturnAny: g.usages.some(canReturn),
    }))
    .sort((a, b) => new Date(b.lastAt) - new Date(a.lastAt));
}

/**
 * TECHNICIAN · 사용 내역 (2026-12-07)
 *   "부품 사용" 탭 안에 있던 카드를 "부품 요청" 옆 탭으로 옮기고, 작업지시별로 묶어서 보여 준다.
 *
 *   목록 : 작업지시별 한 줄 — 작업지시 · 부품 종류 · 가져간 수량 · 반납 수량 · 실사용 수량(가져간 - 반납) · 마지막 등록. 5개씩 쪽
 *          [오늘] 은 오늘 부품을 쓴 작업지시만. 작업지시 번호로 찾기
 *          ✅ GET /inventory/usages (최근 500건까지 모아서 화면에서 묶는다. 서버에 묶어 주는 API 는 없음)
 *   상세 : 작업지시를 누르면 그 작업지시에서 쓴 부품 전부 + 부품마다 [반납] (내가 기록한 것만)
 *          ✅ GET /inventory/usages?workOrderId= (그 작업지시 것만 서버가 걸러 준다 → 500건 제한과 상관없이 전부)
 *          반납 ✅ POST /inventory/returns (D14)
 *
 * prefill.usageFilter: 다른 탭에서 넘어올 때 처음 보기 (부품 사용 탭의 "오늘 사용" 카드 → "TODAY")
 */
export default function UsageHistoryTab({ prefill }) {
  const [filter, setFilter] = useState(prefill?.usageFilter === "TODAY" ? "TODAY" : "ALL");
  const [q, setQ] = useState("");                         // 작업지시 번호 찾기
  const [page, setPage] = useState(0);
  const [openWorkOrderId, setOpenWorkOrderId] = useState(null);   // 상세로 연 작업지시
  const [returning, setReturning] = useState(null);       // 반납할 사용 기록
  const [notice, setNotice] = useState("");
  const recent = useLoad((signal) => loadRecentUsages(signal), [notice]);

  const today = new Date().toDateString();
  const groups = groupByWorkOrder(recent.data?.items || [])
    .filter((g) => filter !== "TODAY" || g.usages.some((u) => new Date(u.occurredAt).toDateString() === today))
    .filter((g) => !q || String(g.workOrderId).includes(q));
  // 반납·검색으로 목록이 줄어 지금 쪽이 비면 마지막 쪽
  const shownPage = Math.min(page, Math.max(0, Math.ceil(groups.length / GROUPS_PER_PAGE) - 1));
  const pageGroups = groups.slice(shownPage * GROUPS_PER_PAGE, (shownPage + 1) * GROUPS_PER_PAGE);

  const onReturned = (r, qty) => { setReturning(null); setNotice(`${qty}개를 반납했습니다. 현재 재고 ${r.remainingQuantity}`); };

  const groupColumns = [
    { key: "workOrderId", label: "작업지시", render: (g) => (
      <button type="button" onClick={() => setOpenWorkOrderId(g.workOrderId)} className="font-semibold text-fixops-primary hover:underline">
        WO-{g.workOrderId}
      </button>
    ) },
    // 부품 종류는 "종", 수량은 "개" — 단위를 나눠서 헷갈리지 않게
    { key: "partCount", label: "부품 종류", render: (g) => `${g.partCount}종` },
    // 가져간 = 사용 등록한 수량(창고에서 꺼낸 것), 반납 = 되돌린 수량, 실사용 = 가져간 - 반납 (실제로 쓴 것)
    // "요청" 은 [부품 요청] 탭과 헷갈려서 쓰지 않는다 (2026-12-07)
    { key: "taken", label: "가져간 수량", render: (g) => `${g.used}개` },
    { key: "returned", label: "반납 수량", render: (g) => (g.returned > 0 ? `${g.returned}개` : <span className="text-fixops-muted">-</span>) },
    { key: "net", label: "실사용 수량", render: (g) => <b>{g.used - g.returned}개</b> },
    { key: "lastAt", label: "마지막 등록", render: (g) => formatTime(g.lastAt) },
    { key: "actions", label: "", className: "text-right", render: (g) => (
      <Button variant="secondary" size="sm" onClick={() => setOpenWorkOrderId(g.workOrderId)}>
        부품 보기{g.canReturnAny ? " · 반납 가능" : ""}
      </Button>
    ) },
  ];

  return (
    <>
      {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
      {openWorkOrderId != null ? (
        <WorkOrderUsages key={`${openWorkOrderId}-${notice}`} workOrderId={openWorkOrderId}
          onBack={() => setOpenWorkOrderId(null)} onReturn={setReturning} />
      ) : (
        <Card className="mb-5 p-6">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
            <h2 className="text-[16px] font-bold">사용 내역 <span className="text-[13px] font-normal text-fixops-muted">작업지시별</span></h2>
            <div className="flex flex-wrap items-center gap-3">
              <input value={q} onChange={(e) => { setQ(e.target.value.replace(/\D/g, "")); setPage(0); }} inputMode="numeric"
                placeholder="⌕ 작업지시 번호" aria-label="작업지시 번호로 찾기"
                className="h-10 w-full rounded-[9px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100 sm:w-[180px]" />
              <Pills value={filter} onChange={(v) => { setFilter(v); setPage(0); }}
                options={[{ value: "TODAY", label: "오늘" }, { value: "ALL", label: "전체" }]} />
            </div>
          </div>
          {recent.error && <Alert tone="error">{recent.error}</Alert>}
          {recent.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
            : <Table columns={groupColumns} rows={pageGroups} rowKey={(g) => g.workOrderId}
                empty={q ? "해당 작업지시의 사용 내역이 없습니다." : filter === "TODAY" ? "오늘 부품을 쓴 작업지시가 없습니다." : "아직 사용 내역이 없습니다."} />}
          {!recent.loading && <Pagination page={shownPage} size={GROUPS_PER_PAGE} total={groups.length} onChange={setPage} />}
          <p className="mt-4 border-t border-fixops-border pt-4 text-[12px] text-fixops-muted">
            작업지시를 누르면 그 작업에서 쓴 부품을 보고, 쓰지 않은 부품을 반납할 수 있습니다.
            {recent.data?.truncated && " (목록은 최근 사용 500건까지 묶어서 보여 줍니다)"}
          </p>
        </Card>
      )}

      {returning && <ReturnModal usage={returning} onClose={() => setReturning(null)} onDone={onReturned} />}
    </>
  );
}

/**
 * 작업지시 하나의 사용 부품 (상세). 서버가 그 작업지시 것만 걸러 준다 (최대 100건)
 * 위: [← 목록으로] · WO 번호 · 요약(부품 N종 · 총 사용 · 반납) / 아래: 부품별 표 + [반납]
 */
function WorkOrderUsages({ workOrderId, onBack, onReturn }) {
  const usages = useLoad((signal) => listUsagesPage({ workOrderId, page: 0, size: 100 }, signal), [workOrderId]);
  const items = usages.data?.items || [];
  const used = items.reduce((n, u) => n + u.quantity, 0);
  const returned = items.reduce((n, u) => n + u.returned, 0);

  const columns = [
    { key: "partName", label: "부품", className: "font-semibold" },
    { key: "quantity", label: "수량", render: (u) => <UsedQuantity usage={u} /> },
    { key: "occurredAt", label: "사용 시각", render: (u) => formatTime(u.occurredAt) },
    { key: "actions", label: "", className: "text-right", render: (u) => canReturn(u)
      ? <Button variant="secondary" size="sm" onClick={() => onReturn(u)}>반납</Button> : null },
  ];

  return (
    <Card className="mb-5 p-6">
      <button type="button" onClick={onBack} className="mb-3 text-[13px] font-semibold text-fixops-primary hover:underline">← 목록으로</button>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
        <h2 className="text-[18px] font-bold">WO-{workOrderId} <span className="text-[14px] font-normal text-fixops-muted">사용 부품</span></h2>
        {!usages.loading && items.length > 0 && (
          <p className="text-[13px] text-fixops-muted">
            부품 <b className="text-fixops-text">{new Set(items.map((u) => u.partId)).size}</b>종 · 가져간 <b className="text-fixops-text">{used}</b>개
            {returned > 0 && <> · 반납 <b className="text-fixops-text">{returned}</b>개</>} · 실사용 <b className="text-fixops-text">{used - returned}</b>개
          </p>
        )}
      </div>
      {usages.error && <Alert tone="error">{usages.error}</Alert>}
      {usages.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
        : <Table columns={columns} rows={items} rowKey={(u) => u.usageId} empty="이 작업지시에서 쓴 부품이 없습니다." />}
      <p className="mt-4 border-t border-fixops-border pt-4 text-[12px] text-fixops-muted">
        쓰지 않은 부품은 [반납] 으로 재고에 되돌립니다. 반납은 그 사용을 기록한 사람만 할 수 있습니다.
      </p>
    </Card>
  );
}
