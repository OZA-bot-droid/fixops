import { useEffect, useState } from "react";
import { Alert, Card } from "../../../components/ui";
import { getPart, inventoryErrorMessage, listAllMovements, listMovementsPage } from "../inventoryApi";
import { Delta, MovementBadge, Pagination, Pills, Table, downloadCsv, formatDateTime, formatTime, movementLabel } from "../inventoryUi";
import PartHistoryPanel from "./PartHistoryPanel";
import useLoad, { PAGE_SIZE, usePage } from "./useLoad";

/**
 * ADMIN · 재고 변동 이력 (Figma 27) = 원장(stock_movement) 조회
 *   ✅ GET /inventory/movements (D12)
 *   한 쪽 20건, 아래 쪽 번호로 넘긴다. 검색(q)도 서버가 거른다 (2026-11-30)
 *   부품명을 누르면 목록 자리가 그 부품의 상세 변동 이력(PartHistoryPanel, 부품재고목록과 같은 화면)으로 바뀐다.
 *   [← 목록으로] 를 누르면 보던 검색·구분·쪽 그대로 돌아온다
 *   [CSV 내려받기] (2026-12-03): 지금 고른 구분·검색 조건의 이력 전부(모든 쪽)를 엑셀에서 열리는 CSV 로 받는다
 */

export default function StockHistoryTab() {
  const [type, setType] = useState("ALL");
  const [q, setQ] = useState("");
  const [page, setPage, fixEmpty] = usePage(`${type}|${q}`);   // 구분·검색을 바꾸면 1쪽부터
  const { loading, error, data, reload } = useLoad((signal) => listMovementsPage({ type, q, page, size: PAGE_SIZE }, signal), [type, q, page]);
  useEffect(() => fixEmpty(data), [data, fixEmpty]);
  const [selectedId, setSelectedId] = useState(null);   // 상세 이력을 볼 부품 번호
  // 원장 한 줄에는 부품 번호·이름만 있어서, 상세 화면에 필요한 부품 정보(수량·안전 재고·사진 등)를 따로 받는다
  const selected = useLoad((signal) => (selectedId ? getPart(selectedId, signal) : Promise.resolve(null)), [selectedId]);
  const [exporting, setExporting] = useState(null);   // 내려받는 중이면 { done, total }
  const [exportError, setExportError] = useState("");

  async function exportCsv() {
    setExportError("");
    setExporting({ done: 0, total: data?.total ?? 0 });
    try {
      const { items, truncated } = await listAllMovements({ type, q }, { onProgress: (done, total) => setExporting({ done, total }) });
      const headers = ["일시", "SKU", "부품명", "구분", "변동", "변동 후 재고", "작업지시", "처리자", "메모"];
      const rows = items.map((m) => [
        formatDateTime(m.occurredAt), m.sku, m.name, movementLabel(m.type), m.delta, m.remaining,
        m.workOrderId ? `WO-${m.workOrderId}` : "", m.actorId ? `회원 #${m.actorId}` : "", m.rawNote,
      ]);
      const stamp = formatDateTime(new Date().toISOString()).replace(/[-: ]/g, "").slice(0, 12);   // 202612031405
      const what = [type !== "ALL" && movementLabel(type), q.trim()].filter(Boolean).join("_");
      downloadCsv(`재고변동이력_${stamp}${what ? `_${what}` : ""}.csv`, headers, rows);
      if (truncated) setExportError("이력이 너무 많아 최근 10,000건만 내려받았습니다. 구분이나 검색으로 범위를 줄여 주세요.");
    } catch (err) {
      setExportError(inventoryErrorMessage(err));
    } finally {
      setExporting(null);
    }
  }

  const columns = [
    { key: "occurredAt", label: "일시", render: (m) => formatTime(m.occurredAt) },
    { key: "partName", label: "부품", render: (m) => (
      <button type="button" onClick={() => setSelectedId(m.partId)} title="이 부품의 상세 변동 이력 보기"
        className="text-left font-semibold underline-offset-4 hover:text-fixops-primary hover:underline">{m.partName}</button>
    ) },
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
          {/* 색은 옆의 [전체]·[입고] 버튼(Pills)과 같게 (2026-12-03) */}
          <button type="button" onClick={exportCsv} disabled={!!exporting || !data?.total}
            title="지금 고른 구분·검색 조건의 이력 전부를 엑셀에서 열리는 CSV 파일로 받습니다"
            className="rounded-full bg-fixops-background px-4 py-2 text-[12px] font-semibold text-fixops-muted hover:text-fixops-text disabled:cursor-not-allowed disabled:opacity-50 sm:ml-auto">
            {exporting ? `내려받는 중… ${exporting.done}/${exporting.total}` : `CSV 내려받기${data?.total ? ` (${data.total}건)` : ""}`}
          </button>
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
              : <Table columns={columns} rows={data?.items || []} rowKey={(m) => m.movementId} empty="변동 이력이 없습니다." />}
            {!loading && data && <Pagination page={page} size={PAGE_SIZE} total={data.total} onChange={setPage} />}
          </>
        )}
      </Card>
      {!selectedId && <p className="mt-3 text-[12px] text-fixops-muted">부품명을 누르면 그 부품의 상세 변동 이력을 볼 수 있습니다. 원장은 수정·삭제하지 않습니다.</p>}
    </>
  );
}
