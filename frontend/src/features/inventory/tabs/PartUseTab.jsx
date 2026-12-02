import { useRef, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listParts, listUsages } from "../inventoryApi";
import { Pagination, Pills, StatCard, StockBadge, Table, formatTime } from "../inventoryUi";
import UsePartModal from "./UsePartModal";
import ReturnModal, { UsedQuantity, canReturn } from "./ReturnModal";
import { PartImage } from "../inventoryImages";
import PartGrid, { VIEW_OPTIONS, useViewMode } from "./PartGrid";
import PartHistoryPanel from "./PartHistoryPanel";
import useLoad, { PAGE_SIZE } from "./useLoad";

/**
 * TECHNICIAN · 부품 사용 (Figma 36)
 *   부품 재고 조회 ✅ GET /inventory/parts (활성 부품만, 조회 전용)
 *   사용 등록     ✅ POST /inventory/usages  — 줄마다 [사용] 버튼, 또는 아래 "부품 사용 등록"
 *   부품 요청     → 재고가 없거나 부족하면 줄의 [요청] 버튼으로 "부품 요청" 탭에 부품을 채워서 이동
 *   부품별 이력   SKU·부품명(표) 또는 카드 사진·정보를 누르면 목록 자리가 그 부품의 변동 이력으로 바뀐다
 *                 (보기 + [사용 중지]만, 2026-12-01). 중지하면 사용 중 목록에서 빠진다. [← 목록으로] 로 복귀
 *   보기 방식     [카드 | 표] (기본 카드, 관리자 목록과 따로 기억). 한 쪽 20개, 아래 쪽 번호
 *                 (사용 가능·부족 필터가 화면에서 거르는 방식이라 쪽도 화면에서 나눈다. 활성 부품 최대 100개)
 *   사용 내역     ✅ GET /inventory/usages (D12)
 *   요약 카드 4개를 누르면 그 값에 해당하는 목록으로 조회된다
 *     사용 가능 부품 → 부품 표 "사용 가능" / 부족 부품 → 부품 표 "부족"
 *     오늘 사용 → 사용 내역 "오늘" / 최근 사용 → 사용 내역 "전체"
 *
 * TECHNICIAN 은 입고·등록·수정을 할 수 없다 (버튼 자체가 없음, 서버도 403).
 */
export default function PartUseTab({ onNavigate }) {
  const [q, setQ] = useState("");
  const [filter, setFilter] = useState("ALL");
  const [usageFilter, setUsageFilter] = useState("RECENT");   // RECENT: 최근 5건 / TODAY: 오늘 전부 / ALL: 전부
  const partsRef = useRef(null);
  const usagesRef = useRef(null);
  const [view, changeView] = useViewMode("fixops.inventory.useView");   // 기본 카드
  const [page, setPage] = useState(0);
  const [usePart, setUsePart] = useState(undefined);
  const [returning, setReturning] = useState(null);   // 반납할 사용 기록 (D14)
  const [selected, setSelected] = useState(null);     // 변동 이력을 볼 부품   // undefined: 닫힘, null: 부품 미선택으로 열림, 객체: 그 부품으로 열림
  const [notice, setNotice] = useState("");
  const parts = useLoad((signal) => listParts({ q, status: "ACTIVE", size: 100 }, signal), [q, notice]);
  const usages = useLoad(() => listUsages(), [notice]);
  const all = parts.data?.content || [];
  const isShort = (p) => p.quantity < p.safetyStock;
  const list = all.filter((p) => filter === "ALL" || (filter === "SHORT" ? isShort(p) : p.quantity > 0));
  const lastPage = Math.max(0, Math.ceil(list.length / PAGE_SIZE) - 1);
  const shownPage = Math.min(page, lastPage);                         // 필터로 목록이 줄면 마지막 쪽으로
  const pageItems = list.slice(shownPage * PAGE_SIZE, (shownPage + 1) * PAGE_SIZE);
  const today = new Date().toDateString();
  const isToday = (u) => new Date(u.occurredAt).toDateString() === today;
  const allUsages = usages.data || [];
  const todayCount = allUsages.filter(isToday).length;
  const shownUsages = usageFilter === "TODAY" ? allUsages.filter(isToday) : usageFilter === "ALL" ? allUsages : allUsages.slice(0, 5);

  // 카드를 누르면: 필터를 바꾸고 해당 표로 스크롤. 이미 선택된 카드를 다시 누르면 해제
  const scrollTo = (ref) => setTimeout(() => ref.current?.scrollIntoView({ behavior: "smooth", block: "start" }), 0);
  const pickParts = (value) => { setFilter((f) => (f === value ? "ALL" : value)); setPage(0); scrollTo(partsRef); };
  const goPage = (n) => { setPage(n); scrollTo(partsRef); };
  const pickUsages = (value) => { setUsageFilter((f) => (f === value ? "RECENT" : value)); scrollTo(usagesRef); };

  const columns = [
    { key: "sku", label: "SKU", render: (p) => <HistoryLink onClick={() => setSelected(p)} bold>{p.sku}</HistoryLink> },
    { key: "name", label: "부품명", render: (p) => (
      <div className="flex items-center gap-2"><PartImage part={p} className="h-9 w-9" /><HistoryLink onClick={() => setSelected(p)}>{p.name}</HistoryLink></div>
    ) },
    { key: "quantity", label: "재고", render: (p) => <span><b>{p.quantity}</b> <span className="text-fixops-muted">{p.unit || ""}</span></span> },
    { key: "status", label: "상태", render: (p) => <StockBadge part={p} /> },
    { key: "actions", label: "", className: "text-right", render: (p) => <div className="flex justify-end gap-2">{actionButtons(p)}</div> },
  ];
  // [사용] [요청] — 표의 줄 끝과 카드 맨 아래에서 같이 쓴다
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
      {/* 부품별 변동 이력을 볼 때는 요약 카드·사용 내역을 숨기고 이력만 페이지 본문(main)에 보인다 (관리자 화면과 같은 모양) */}
      {!selected && (<>
      <div className="mb-5 grid grid-cols-2 gap-3 sm:gap-4 xl:grid-cols-4">   {/* 모바일에서도 2개씩 (세로로 4개 쌓이면 너무 길다) */}
        <StatCard label="사용 가능 부품" value={`${all.filter((p) => p.quantity > 0).length}종`}
          onClick={() => pickParts("AVAILABLE")} active={filter === "AVAILABLE"} />
        <StatCard label="부족 부품" value={`${all.filter(isShort).length}종`} tone="text-fixops-warning"
          onClick={() => pickParts("SHORT")} active={filter === "SHORT"} />
        <StatCard label="오늘 사용" value={`${todayCount}건`}
          onClick={() => pickUsages("TODAY")} active={usageFilter === "TODAY"} />
        <StatCard label="최근 사용" value={`${allUsages.length}건`}
          onClick={() => pickUsages("ALL")} active={usageFilter === "ALL"} />
      </div>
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
              options={[{ value: "ALL", label: "전체" }, { value: "AVAILABLE", label: "사용 가능" }, { value: "SHORT", label: "부족" }]} />
            <Pills value={view} onChange={changeView} options={VIEW_OPTIONS} />
          </div>
        </div>
        {parts.error && <Alert tone="error">{parts.error}</Alert>}
        {parts.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
          : view === "card" ? <PartGrid parts={pageItems} onOpen={setSelected} actions={(p) => actionButtons(p, true)} />
          : <Table columns={columns} rows={pageItems} rowKey={(p) => p.id} empty="조건에 맞는 부품이 없습니다." />}
        {!parts.loading && <Pagination page={shownPage} size={PAGE_SIZE} total={list.length} onChange={goPage} />}
        <p className="mt-3 text-[12px] text-fixops-muted">SKU·부품명(카드는 사진)을 누르면 그 부품의 재고 변동 이력을 볼 수 있습니다. 재고가 없거나 부족하면 [요청]으로 관리자에게 부품을 요청하세요.</p>
        </>)}
      </Card>

      {!selected && (<>
      <Card className="mb-5 scroll-mt-6 p-6" ref={usagesRef}>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-[16px] font-bold">사용 내역</h2>
          <Pills value={usageFilter} onChange={setUsageFilter}
            options={[{ value: "RECENT", label: "최근 5건" }, { value: "TODAY", label: "오늘" }, { value: "ALL", label: "전체" }]} />
        </div>
        <Table columns={recent} rows={shownUsages} rowKey={(u) => u.usageId}
          empty={usageFilter === "TODAY" ? "오늘 사용한 부품이 없습니다." : "아직 사용 내역이 없습니다."} />
      </Card>

      <Card className="flex flex-wrap items-center justify-between gap-3 p-5">
        <p className="text-[13px] text-fixops-muted">배정된 작업이 진행 중(IN_PROGRESS)일 때만 부품을 사용할 수 있습니다.</p>
        <Button onClick={() => setUsePart(null)}>부품 사용 등록</Button>
      </Card>
      </>)}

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

/** 표 안의 클릭 가능한 글자 (밑줄 → 부품별 변동 이력) */
function HistoryLink({ onClick, bold = false, children }) {
  return (
    <button type="button" onClick={onClick} title="재고 변동 이력 보기"
      className={`text-left underline-offset-4 hover:text-fixops-primary hover:underline ${bold ? "font-semibold" : ""}`}>
      {children}
    </button>
  );
}
