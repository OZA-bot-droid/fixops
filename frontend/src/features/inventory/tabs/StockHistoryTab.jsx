import { useOrganization } from "../../member/OrganizationProvider";
import { partCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useEffect, useState } from "react";
import { Alert, Card } from "../../../components/ui";
import { dateRangeToInstants, getPart, listMovementsPage } from "../inventoryApi";
import { Delta, MovementBadge, Pagination, Pills, Table, formatTime } from "../inventoryUi";
import PartHistoryPanel from "./PartHistoryPanel";
import MovementCsvButton from "./MovementCsvButton";
import useLoad, { PAGE_SIZE, usePage } from "./useLoad";

/**
 * ADMIN · 재고 변동 이력 (Figma 27) = 원장(stock_movement) 조회
 *   ✅ GET /inventory/movements (D12)
 *   한 쪽 20건, 아래 쪽 번호로 넘긴다. 검색(q)도 서버가 거른다 (2026-11-30)
 *   부품명을 누르면 목록 자리가 그 부품의 상세 변동 이력(PartHistoryPanel, 부품재고목록과 같은 화면)으로 바뀐다.
 *   [← 목록으로] 를 누르면 보던 검색·구분·쪽 그대로 돌아온다
 *   [CSV 내려받기] (2026-12-03): 지금 고른 구분·검색·기간 조건의 이력 전부(모든 쪽)를 엑셀에서 열리는 CSV 로 받는다
 *   기간 (2026-12-07): 시작일·종료일을 고르면 서버가 그 기간 기록만 준다 (쪽 번호·건수·CSV 모두 기간 기준).
 *     한쪽만 골라도 된다. 종료일은 그날 하루 전체 포함. "변동 후 재고" 는 기간 앞의 기록까지 반영된 그 시점 재고
 *   목록 (2026-12-07): PC·태블릿(768px 이상)은 지금처럼 표.
 *                      화면이 좁을 때(768px 미만)만 한 줄에 일시 · 부품명만 보이고, 줄을 누르면
 *                      구분 · 변동 · 변동 후 재고 · 작업지시 · 처리자 · 메모가 펼쳐진다.
 *                      [모두 펼치기] / [모두 접기] 로 한 번에. 쪽을 넘겨도 펼친 줄은 기억한다 (번호로)
 */

export default function StockHistoryTab() {
  const caps=partCapabilities(useOrganization());
  const [type, setType] = useState("ALL");
  const [q, setQ] = useState("");
  const [fromDate, setFromDate] = useState("");   // 기간 시작일 "2026-12-01" (빈 값 = 처음부터)
  const [toDate, setToDate] = useState("");       // 기간 종료일 (빈 값 = 지금까지)
  const range = dateRangeToInstants(fromDate, toDate);
  const period = fromDate || toDate ? `${fromDate || "처음"}~${toDate || "오늘"}` : "";
  const [page, setPage, fixEmpty] = usePage(`${type}|${q}|${fromDate}|${toDate}`);   // 구분·검색·기간을 바꾸면 1쪽부터
  const { loading, error, data, reload } = useLoad((signal) => listMovementsPage({ type, q, ...range, page, size: PAGE_SIZE }, signal),
    [type, q, fromDate, toDate, page]);
  useEffect(() => fixEmpty(data), [data, fixEmpty]);
  const [selectedId, setSelectedId] = useState(null);   // 상세 이력을 볼 부품 번호
  // 원장 한 줄에는 부품 번호·이름만 있어서, 상세 화면에 필요한 부품 정보(수량·안전 재고·사진 등)를 따로 받는다
  const selected = useLoad((signal) => (caps.read && selectedId ? getPart(selectedId, signal) : Promise.resolve(null)), [selectedId,caps.read]);
  const [exportError, setExportError] = useState("");   // CSV 내려받기 실패·잘림 문구

  const [openIds, setOpenIds] = useState(() => new Set());   // 좁은 화면에서 펼친 줄 (movementId)

  // PC·태블릿 표 칸
  const columns = [
    { key: "occurredAt", label: "일시", render: (m) => formatTime(m.occurredAt) },
    { key: "partName", label: "부품", render: (m) => caps.read ? (
      <button type="button" onClick={() => setSelectedId(m.partId)} title="이 부품의 상세 변동 이력 보기"
        className="text-left font-semibold underline-offset-4 hover:text-fixops-primary hover:underline">{m.partName}</button>
    ) : m.partName },
    { key: "type", label: "구분", render: (m) => <MovementBadge type={m.type} /> },
    { key: "delta", label: "변동", render: (m) => <Delta value={m.delta} /> },
    { key: "remaining", label: "변동 후 재고" },
    { key: "actor", label: "처리자" },
    { key: "note", label: "메모", render: (m) => m.note || "—" },
  ];

  return (
    <>
      {/* 부품별 변동 이력을 보는 동안에는 검색·구분 카드를 숨긴다 (값은 그대로 남아 [← 목록으로] 때 다시 보임) */}
      {!selectedId && (
      <Card className="mb-5 p-5">
        <div className="flex flex-wrap items-center gap-3">
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="⌕ SKU, 부품명 검색"
            className="h-10 w-full flex-1 rounded-[9px] sm:w-auto sm:min-w-[260px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100" />
          <Pills value={type} onChange={setType}
            options={[{ value: "ALL", label: "전체" }, { value: "RECEIPT", label: "입고" }, { value: "USAGE", label: "사용" }, { value: "STOCK_RETURN", label: "반납" }, { value: "ADJUSTMENT", label: "조정" }]} />
          {/* 지금 조건(구분·검색)의 이력 전부를 CSV 로. 0건이면 누를 수 없다 */}
          {/* 지금 조건(구분·검색)의 이력 전부를 CSV 로. 모양은 옆 버튼과 같게 */}
          <MovementCsvButton type={type} q={q} {...range} period={period} total={data?.total} disabled={!data} onError={setExportError} className="sm:ml-auto" />
        </div>
        {/* 기간: 시작일 ~ 종료일 (2026-12-07) */}
        <div className="mt-3 flex flex-wrap items-end gap-3">
          <label className="grid gap-1 text-[12px] font-semibold text-fixops-muted">
            시작일
            <input type="date" value={fromDate} max={toDate || undefined} onChange={(e) => setFromDate(e.target.value)}
              className="h-10 rounded-[9px] bg-fixops-background px-3 text-[13px] text-fixops-text outline-none focus:ring-2 focus:ring-blue-100" />
          </label>
          <span className="pb-2 text-fixops-muted">~</span>
          <label className="grid gap-1 text-[12px] font-semibold text-fixops-muted">
            종료일
            <input type="date" value={toDate} min={fromDate || undefined} onChange={(e) => setToDate(e.target.value)}
              className="h-10 rounded-[9px] bg-fixops-background px-3 text-[13px] text-fixops-text outline-none focus:ring-2 focus:ring-blue-100" />
          </label>
          {/* 자주 쓰는 기간 */}
          {[["오늘", 0], ["최근 7일", 6], ["최근 30일", 29]].map(([label, days]) => (
            <button key={label} type="button" onClick={() => { const t = localYmd(0); setFromDate(localYmd(days)); setToDate(t); }}
              className="h-10 rounded-full bg-fixops-background px-4 text-[12px] font-semibold text-fixops-muted hover:text-fixops-text">{label}</button>
          ))}
          {(fromDate || toDate) && (
            <button type="button" onClick={() => { setFromDate(""); setToDate(""); }}
              className="h-10 px-2 text-[12px] font-semibold text-fixops-primary hover:underline">기간 지우기</button>
          )}
        </div>
        {exportError && <div className="mt-3"><Alert tone="error">{exportError}</Alert></div>}
      </Card>
      )}
      <Card className="p-3">
        {selectedId ? (
          selected.loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
            : selected.error ? (
              <div className="grid gap-3 p-3">
                <Alert tone="error">{selected.error}</Alert>
                <button type="button" className="justify-self-start text-[13px] text-fixops-primary" onClick={() => setSelectedId(null)}>← 목록으로</button>
              </div>
            )
            : selected.data && <PartHistoryPanel key={selectedId} part={selected.data} onBack={() => setSelectedId(null)} onChanged={reload} />
        ) : (
          <>
            {error && <div className="p-3"><Alert tone="error">{error}</Alert></div>}
            {loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
              : (<>
                {/* PC·태블릿: 표 (Table 안의 휴대폰용 카드는 이 감싸개 때문에 보이지 않는다) */}
                <div className="hidden md:block">
                  <Table columns={columns} rows={data?.items || []} rowKey={(m) => m.movementId} empty="변동 이력이 없습니다." />
                </div>
                {/* 좁은 화면: 일시 · 부품명만, 눌러서 펼치기 */}
                <div className="md:hidden">
                  <MovementFoldList items={data?.items || []} openIds={openIds} setOpenIds={setOpenIds} onOpenPart={caps.read ? setSelectedId : null} />
                </div>
              </>)}
            {!loading && data && <Pagination page={page} size={PAGE_SIZE} total={data.total} onChange={setPage} />}
          </>
        )}
      </Card>
      {!selectedId && <p className="mt-3 text-[12px] text-fixops-muted">{caps.read && "부품명을 누르면 상세 변동 이력을 볼 수 있습니다. "}원장은 수정·삭제하지 않습니다.</p>}
    </>
  );
}

/**
 * 접고 펼치는 변동 이력 목록 (2026-12-07, 좁은 화면 전용)
 *   접힌 줄 : [▸] 일시 · 부품명 (부품명을 누르면 그 부품의 상세 변동 이력)
 *   펼친 줄 : 구분 · 변동 · 변동 후 재고 · 작업지시 · 처리자 · 메모
 *   부품명은 따로 버튼이라 줄 펼치기 버튼과 겹치지 않게 나눈다 (버튼 안에 버튼을 넣을 수 없어서)
 */
function MovementFoldList({ items, openIds, setOpenIds, onOpenPart }) {
  if (items.length === 0) return <p className="px-2 py-12 text-center text-[13px] text-fixops-muted">변동 이력이 없습니다.</p>;
  const toggle = (id) => setOpenIds((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; });
  const allOpen = items.every((m) => openIds.has(m.movementId));
  const setAll = (open) => setOpenIds((s) => {
    const n = new Set(s);
    items.forEach((m) => (open ? n.add(m.movementId) : n.delete(m.movementId)));
    return n;
  });

  return (
    <div>
      <div className="flex items-center justify-between px-3 pb-2 pt-1 text-[12px] text-fixops-muted">
        <span>일시 · 부품명 (줄을 누르면 자세히)</span>
        <button type="button" onClick={() => setAll(!allOpen)} className="font-semibold text-fixops-primary hover:underline">
          {allOpen ? "모두 접기" : "모두 펼치기"}
        </button>
      </div>
      <ul className="divide-y divide-fixops-border border-t border-fixops-border">
        {items.map((m) => {
          const open = openIds.has(m.movementId);
          const detailId = `movement-${m.movementId}`;
          return (
            <li key={m.movementId}>
              <div className={`flex items-center gap-3 px-3 py-3 text-[13px] ${open ? "bg-fixops-background/60" : ""}`}>
                <button type="button" onClick={() => toggle(m.movementId)} aria-expanded={open} aria-controls={detailId}
                  className="flex shrink-0 items-center gap-2 text-left text-fixops-muted hover:text-fixops-text">
                  <span className={`inline-block w-3 transition-transform ${open ? "rotate-90" : ""}`} aria-hidden="true">▸</span>
                  <span className="whitespace-nowrap tabular-nums">{formatTime(m.occurredAt)}</span>
                </button>
                {onOpenPart ? <button type="button" onClick={() => onOpenPart(m.partId)} title="이 부품의 상세 변동 이력 보기"
                  className="min-w-0 truncate text-left font-semibold underline-offset-4 hover:text-fixops-primary hover:underline">{m.partName}</button> : <span className="min-w-0 truncate">{m.partName}</span>}
                {/* 남는 자리를 눌러도 펼쳐지게 */}
                <button type="button" onClick={() => toggle(m.movementId)} aria-label={open ? "접기" : "펼치기"} tabIndex={-1}
                  className="h-6 min-w-0 flex-1" />
              </div>
              {open && (
                <dl id={detailId} className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 bg-fixops-background/60 px-3 pb-4 pl-8 text-[13px] sm:grid-cols-[auto_1fr_auto_1fr_auto_1fr]">
                  <dt className="text-fixops-muted">구분</dt><dd><MovementBadge type={m.type} /></dd>
                  <dt className="text-fixops-muted">변동</dt><dd><Delta value={m.delta} /></dd>
                  <dt className="text-fixops-muted">변동 후 재고</dt><dd>{m.remaining}</dd>
                  <dt className="text-fixops-muted">작업지시</dt><dd>{m.workOrderId ? `WO-${m.workOrderId}` : "—"}</dd>
                  <dt className="text-fixops-muted">처리자</dt><dd>{m.actor}</dd>
                  <dt className="text-fixops-muted">메모</dt><dd className="min-w-0 whitespace-pre-wrap break-words">{m.rawNote || "—"}</dd>
                </dl>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}

/** 오늘에서 days 일 전 날짜 "2026-12-07" (내 컴퓨터 기준) */
function localYmd(days) {
  const d = new Date();
  d.setDate(d.getDate() - days);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
