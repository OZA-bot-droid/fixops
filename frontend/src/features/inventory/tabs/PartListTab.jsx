import { useRef, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listParts } from "../inventoryApi";
import { Pagination, Pills } from "../inventoryUi";
import PartHistoryPanel from "./PartHistoryPanel";
import PartGrid from "./PartGrid";
import useLoad from "./useLoad";

/**
 * ADMIN · 부품·재고 목록 (Figma 24) — GET /inventory/parts
 *   카드로만 보여 준다: 쇼핑몰 검색 결과처럼 사진이 위, 부품 정보가 아래인 카드를 격자로 나열
 *     (카드/표 전환은 2026-12-02 에 없앴다)
 *   한 쪽에 20개 (PC 에서 5칸 × 4줄), 그 뒤는 아래 쪽 번호로 넘겨 본다 (서버 page·size 사용)
 *   카드를 누르면 목록 자리가 그 부품의 재고 변동 이력으로 바뀐다
 *   (PartHistoryPanel, [← 목록으로]로 복귀)
 */
const PAGE_SIZE = 20;   // 5칸 × 4줄

export default function PartListTab({ onNavigate }) {
  const [q, setQ] = useState("");
  const [status, setStatus] = useState("ACTIVE");
  const [lowStockOnly, setLowStockOnly] = useState(false);
  const [page, setPage] = useState(0);              // 0부터 (화면에는 1부터)
  const top = useRef(null);
  // 검색어·필터가 바뀌면 1쪽부터 다시
  const filter = (setter) => (v) => { setter(v); setPage(0); };
  const goPage = (n) => { setPage(n); top.current?.scrollIntoView({ behavior: "smooth", block: "start" }); };
  const [selected, setSelected] = useState(null);   // 이력을 볼 부품
  const { loading, error, data, reload } = useLoad((signal) => listParts({ q, status, lowStockOnly, page, size: PAGE_SIZE }, signal), [q, status, lowStockOnly, page]);
  const parts = data?.content || [];

  return (
    <>
      {/* 부품별 변동 이력을 보는 동안에는 검색·필터 카드를 숨긴다 (값은 그대로 남아 [← 목록으로] 때 다시 보임) */}
      {!selected && (
      <Card className="mb-5 scroll-mt-4 p-5" ref={top}>
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="grid flex-1 gap-3">
            <div className="flex items-center justify-between gap-3">
              <p className="text-[14px] font-semibold">전체 항목 <span className="text-fixops-muted">{data ? data.totalElements : ""}</span></p>
            </div>
            <div className="flex flex-wrap items-center gap-3">
              <input value={q} onChange={(e) => filter(setQ)(e.target.value)} placeholder="⌕ SKU, 부품명 검색"
                className="h-10 w-full flex-1 rounded-[9px] sm:w-auto sm:min-w-[260px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100" />
              <Pills value={status} onChange={filter(setStatus)}
                options={[{ value: "ACTIVE", label: "사용 중" }, { value: "INACTIVE", label: "비활성" }, { value: "ALL", label: "전체" }]} />
              <label className="flex items-center gap-2 text-[12px] text-fixops-muted">
                <input type="checkbox" checked={lowStockOnly} onChange={(e) => filter(setLowStockOnly)(e.target.checked)} /> 안전 재고 미만만
              </label>
            </div>
          </div>
          <Button onClick={() => onNavigate("receive")}>+ 신규 등록</Button>
        </div>
      </Card>
      )}
      {/* 같은 카드 자리에서 "부품 카드 목록" ↔ "선택한 부품의 변동 이력"을 바꿔 보여 준다 */}
      <Card className="p-3">
        {selected ? (
          <PartHistoryPanel part={selected} onBack={() => setSelected(null)} onChanged={reload} />
        ) : (
          <>
            {error && <div className="p-3"><Alert tone="error">{error}</Alert></div>}
            {loading ? <p className="p-8 text-center text-fixops-muted" role="status">불러오는 중…</p>
              : parts.length ? <PartGrid parts={parts} onOpen={setSelected} />
              : <p className="p-8 text-center text-fixops-muted">조건에 맞는 부품이 없습니다.</p>}
            {!loading && data && <Pagination page={page} size={PAGE_SIZE} total={data.totalElements} onChange={goPage} />}
          </>
        )}
      </Card>
      {!selected && <p className="mt-3 text-[12px] text-fixops-muted">카드를 누르면 그 부품의 재고 변동 이력을 볼 수 있습니다.</p>}
    </>
  );
}

