import { useRef, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listParts, listUsages, listUsagesPage } from "../inventoryApi";
import { Pagination, Pills, StatCard, Table, formatTime } from "../inventoryUi";
import UsePartModal from "./UsePartModal";
import ReturnModal, { UsedQuantity, canReturn } from "./ReturnModal";
import PartGrid from "./PartGrid";
import PartHistoryPanel from "./PartHistoryPanel";
import useLoad from "./useLoad";

// 부품 카드는 한 쪽에 10개 = PC 에서 5칸 × 2줄 (2026-12-04). 다른 화면(관리자 목록 20개 = 5 × 4)과 따로 정한다
const CARDS_PER_PAGE = 10;
// 사용 내역 [전체] 는 한 쪽에 5건씩, 서버에서 쪽을 나눠 받는다 (2026-12-04)
const USAGES_PER_PAGE = 5;

/**
 * TECHNICIAN · 부품 사용 (Figma 36)
 *   부품 재고 조회 ✅ GET /inventory/parts (활성 부품만, 조회 전용)
 *   사용 등록     ✅ POST /inventory/usages  — 줄마다 [사용] 버튼, 또는 사용 내역 카드의 [부품 사용 등록]
 *   부품 요청     → 재고가 없거나 부족하면 줄의 [요청] 버튼으로 "부품 요청" 탭에 부품을 채워서 이동
 *   부품별 이력   카드 사진·정보를 누르면 목록 자리가 그 부품의 변동 이력으로 바뀐다
 *                 (보기 + [사용 중지]만, 2026-12-01). 중지하면 사용 중 목록에서 빠진다. [← 목록으로] 로 복귀
 *   보기 방식     카드로만 보여 준다 (카드/표 전환은 2026-12-02 에 없앴다). 한 쪽 10개(PC 5칸 × 2줄), 아래 쪽 번호
 *                 (사용 가능·부족 필터가 화면에서 거르는 방식이라 쪽도 화면에서 나눈다. 활성 부품 최대 100개)
 *   사용 내역     ✅ GET /inventory/usages (D12)
 *   요약 카드 4개를 누르면 그 값에 해당하는 목록으로 조회된다
 *     사용 가능 부품 → 부품 표 "사용 가능" / 부족 부품 → 부품 표 "부족"
 *     오늘 사용 → 사용 내역 "오늘" / 비활성 부품 → 부품 목록 "비활성" (2026-12-02, 원래 "최근 사용")
 *
 * TECHNICIAN 은 입고·등록·수정을 할 수 없다 (버튼 자체가 없음, 서버도 403).
 */
export default function PartUseTab({ onNavigate }) {
  const [q, setQ] = useState("");
  const [filter, setFilter] = useState("ALL");
  const [usageFilter, setUsageFilter] = useState("RECENT");   // RECENT: 최근 5건 / TODAY: 오늘 전부 / ALL: 전부
  const partsRef = useRef(null);
  const usagesRef = useRef(null);
  const [page, setPage] = useState(0);
  const [usePart, setUsePart] = useState(undefined);
  const [returning, setReturning] = useState(null);   // 반납할 사용 기록 (D14)
  const [selected, setSelected] = useState(null);     // 변동 이력을 볼 부품   // undefined: 닫힘, null: 부품 미선택으로 열림, 객체: 그 부품으로 열림
  const [notice, setNotice] = useState("");
  // 사용 중 + 사용 중지 부품을 함께 받는다. "전체"는 둘 다(사용 중 먼저, 중지는 뒤에), "비활성"은 중지만 (2026-12-02)
  const parts = useLoad((signal) => listParts({ q, status: "ALL", size: 100 }, signal), [q, notice]);
  const usages = useLoad(() => listUsages(), [notice]);   // 최근 100건: 요약 카드·[최근 4건]·[오늘]에 씀
  const [usagePage, setUsagePage] = useState(0);          // [전체] 의 쪽 번호 (0부터)
  // [전체] 일 때만 서버에 그 쪽 5건을 묻는다 (100건이 넘어도 끝까지 볼 수 있게)
  const usagesAll = useLoad((signal) => (usageFilter === "ALL"
    ? listUsagesPage({ page: usagePage, size: USAGES_PER_PAGE }, signal)
    : Promise.resolve(null)), [usageFilter, usagePage, notice]);
  const everything = parts.data?.content || [];
  const all = everything.filter((p) => p.status !== "INACTIVE");          // 사용 중인 부품 (요약 카드·사용 등록은 이것만)
  const inactiveParts = everything.filter((p) => p.status === "INACTIVE"); // 사용 중지된 부품
  const isShort = (p) => p.quantity < p.safetyStock;
  const list = filter === "INACTIVE" ? inactiveParts
    : filter === "ALL" ? [...all, ...inactiveParts]
    : all.filter((p) => (filter === "SHORT" ? isShort(p) : p.quantity > 0));
  const lastPage = Math.max(0, Math.ceil(list.length / CARDS_PER_PAGE) - 1);
  const shownPage = Math.min(page, lastPage);                         // 필터로 목록이 줄면 마지막 쪽으로
  const pageItems = list.slice(shownPage * CARDS_PER_PAGE, (shownPage + 1) * CARDS_PER_PAGE);
  const today = new Date().toDateString();
  const isToday = (u) => new Date(u.occurredAt).toDateString() === today;
  const allUsages = usages.data || [];
  const todayCount = allUsages.filter(isToday).length;
  const shownUsages = usageFilter === "TODAY" ? allUsages.filter(isToday)
    : usageFilter === "ALL" ? usagesAll.data?.items || []
    : allUsages.slice(0, 4);

  // 카드를 누르면: 필터를 바꾸고 해당 표로 스크롤. 이미 선택된 카드를 다시 누르면 해제
  const scrollTo = (ref) => setTimeout(() => ref.current?.scrollIntoView({ behavior: "smooth", block: "start" }), 0);
  const pickParts = (value) => { setFilter((f) => (f === value ? "ALL" : value)); setPage(0); scrollTo(partsRef); };
  const goPage = (n) => { setPage(n); scrollTo(partsRef); };
  // 사용 내역 보기를 바꾸면 [전체] 의 쪽 번호는 1쪽부터
  const changeUsageFilter = (value) => { setUsageFilter(value); setUsagePage(0); };
  const pickUsages = (value) => { changeUsageFilter(usageFilter === value ? "RECENT" : value); scrollTo(usagesRef); };

  // [사용] [요청] — 카드 맨 아래
  function actionButtons(p, compact = false) {
    return (
      <>
        <Button size={compact ? "none" : "sm"} className={`min-w-0 flex-1 whitespace-nowrap ${compact ? "min-h-9 px-1 text-xs" : ""}`} disabled={p.quantity === 0} onClick={() => setUsePart(p)}>사용</Button>
        <Button size={compact ? "none" : "sm"} className={`min-w-0 flex-1 whitespace-nowrap ${compact ? "min-h-9 px-1 text-xs" : ""}`} variant={isShort(p) ? "primary" : "secondary"}
          onClick={() => onNavigate("request", { partId: p.id, partName: `${p.sku} · ${p.name}`, quantity: Math.max(p.safetyStock - p.quantity, 1) })}>
          요청
        </Button>
      </>
    );
  }

  const recent = [
    { key: "workOrderId", label: "작업지시", className: "font-semibold", render: (u) => `WO-${u.workOrderId}` },
    { key: "partName", label: "부품" },
    { key: "quantity", label: "수량", render: (u) => <UsedQuantity usage={u} /> },
    { key: "occurredAt", label: "시각", render: (u) => formatTime(u.occurredAt) },
    { key: "actions", label: "", className: "text-right", render: (u) => canReturn(u)
      ? <Button variant="secondary" size="sm" onClick={() => setReturning(u)}>반납</Button> : null },
  ];

  return (
    <>
      {notice && <div className="mb-4"><Alert tone="success">{notice}</Alert></div>}
      {/* 화면 순서: 요약 카드 → 사용 내역(+ [부품 사용 등록]) → 작업별 부품 및 재고 (2026-12-04)
          부품별 변동 이력을 볼 때는 요약 카드·사용 내역·등록 카드를 숨기고 이력만 페이지 본문(main)에 보인다 (관리자 화면과 같은 모양) */}
      {!selected && (<>
      <div className="mb-5 grid grid-cols-2 gap-3 sm:gap-4 xl:grid-cols-4">   {/* 모바일에서도 2개씩 (세로로 4개 쌓이면 너무 길다) */}
        <StatCard label="오늘 사용" value={`${todayCount}건`}
          onClick={() => pickUsages("TODAY")} active={usageFilter === "TODAY"} />
        <StatCard label="사용 가능 부품" value={`${all.filter((p) => p.quantity > 0).length}종`}
          onClick={() => pickParts("AVAILABLE")} active={filter === "AVAILABLE"} />
        <StatCard label="부족 부품" value={`${all.filter(isShort).length}종`} tone="text-fixops-warning"
          onClick={() => pickParts("SHORT")} active={filter === "SHORT"} />
        
        <StatCard label="비활성 부품" value={`${inactiveParts.length}종`} tone="text-fixops-muted"
          onClick={() => pickParts("INACTIVE")} active={filter === "INACTIVE"} />
      </div>
      

      {/* 사용 내역을 부품 목록보다 위에 (2026-12-04). 방금 쓴 부품·반납할 기록을 먼저 보게 */}
      <Card className="mb-5 scroll-mt-6 p-6" ref={usagesRef}>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-[16px] font-bold">사용 내역</h2>
          <Pills value={usageFilter} onChange={changeUsageFilter}
            options={[{ value: "TODAY", label: "오늘" },{ value: "RECENT", label: "최근 4건" }, { value: "ALL", label: "전체" }]} />
        </div>
        {usageFilter === "ALL" && usagesAll.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
          : <Table columns={recent} rows={shownUsages} rowKey={(u) => u.usageId}
              empty={usageFilter === "TODAY" ? "오늘 사용한 부품이 없습니다." : "아직 사용 내역이 없습니다."} />}
        {/* [전체] 일 때만 아래 쪽 번호 (5건씩) */}
        {usageFilter === "ALL" && usagesAll.data && (
          <Pagination page={usagePage} size={USAGES_PER_PAGE} total={usagesAll.data.total} onChange={setUsagePage} />
        )}
        {/* 카드 아래: 안내 + [부품 사용 등록] (2026-12-04, 따로 있던 등록 카드를 이 카드 안으로) */}
        <div className="mt-4 flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border pt-4">
          <p className="text-[13px] text-fixops-muted">배정된 작업이 진행 중일 때만 부품을 사용할 수 있습니다.</p>
          <Button onClick={() => setUsePart(null)}>부품 사용 등록</Button>
        </div>
      </Card>
      </>)}

      <Card className={`mb-5 scroll-mt-6 ${selected ? "p-3" : "p-6"}`} ref={partsRef}>
        {selected ? (
          // 부품별 변동 이력 (보기만). 검색·필터는 숨기고, [← 목록으로] 를 누르면 보던 조건 그대로 돌아온다
          <PartHistoryPanel key={selected.id} part={selected} readOnly canDeactivate
            onBack={() => setSelected(null)} onChanged={parts.reload} />
        ) : (<>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-[18px] font-bold">작업별 부품 및 재고</h2>
          <div className="flex flex-wrap items-center gap-3">
            <input value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} placeholder="⌕ SKU, 부품명 검색"
              className="h-10 w-full rounded-[9px] sm:w-[220px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100" />
            <Pills value={filter} onChange={(v) => { setFilter(v); setPage(0); }}
              options={[{ value: "ALL", label: "전체" }, { value: "AVAILABLE", label: "사용 가능" }, { value: "SHORT", label: "부족" }, { value: "INACTIVE", label: "비활성" }]} />
          </div>
        </div>
        {parts.error && <Alert tone="error">{parts.error}</Alert>}
        {parts.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
          : pageItems.length ? <PartGrid parts={pageItems} onOpen={setSelected}
              actions={(p) => p.status === "INACTIVE"
                ? <p className="w-full py-1.5 text-center text-[11px] text-fixops-muted">사용 중지 · 눌러서 다시 사용 요청</p>
                : actionButtons(p, true)} />
          : <p className="p-8 text-center text-fixops-muted">조건에 맞는 부품이 없습니다.</p>}
        {!parts.loading && <Pagination page={shownPage} size={CARDS_PER_PAGE} total={list.length} onChange={goPage} />}
        </>)}
      </Card>

      

      {returning && (
        <ReturnModal usage={returning} onClose={() => setReturning(null)}
          onDone={(r, qty) => { setReturning(null); setNotice(`${qty}개를 반납했습니다. 현재 재고 ${r.remainingQuantity}`); }} />
      )}
      {usePart !== undefined && (
        <UsePartModal open onClose={() => setUsePart(undefined)} parts={all} defaultPartId={usePart?.id}
          onDone={(r) => setNotice(`부품을 사용했습니다. 남은 재고 ${r.remainingQuantity}`)} />
      )}
    </>
  );
}

