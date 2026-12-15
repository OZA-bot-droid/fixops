import { useOrganization } from "../../member/OrganizationProvider";
import { partCapabilities } from "../inventoryPermissionPolicy.mjs";
import { useRef, useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { listPartRequestsPage, listParts } from "../inventoryApi";
import { Pagination, Pills, StatCard } from "../inventoryUi";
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
 *   요약 카드 4개 (2026-12-04, 기술자 [부품 사용] 화면과 같은 모양): 누르면 그 조건으로 목록을 거른다
 *     사용 중 부품 → [사용 중] / 부족 부품 → [사용 중] + 안전 재고 미만 / 비활성 부품 → [비활성]
 *     요청 대기 → [부품 요청 관리] 탭 (기본이 "대기 중") 으로 이동 (2026-12-04, 원래 "오늘 사용")
 *   건수는 검색어와 상관없는 전체 기준 (서버 totalElements 를 size=1 로 받아 센다)
 */
const PAGE_SIZE = 20;   // 5칸 × 4줄

export default function PartListTab({ onNavigate }) {
  const caps = partCapabilities(useOrganization());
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

  // 요약 카드 건수. 부품 이력에서 입고·조정·사용 중지를 하면 목록과 함께 다시 센다
  const [countVersion, setCountVersion] = useState(0);
  const counts = useLoad(async (signal) => {
    const total = (filters) => listParts({ ...filters, page: 0, size: 1 }, signal).then((r) => r.totalElements);
    const [active, short, inactive, requested] = await Promise.all([
      total({ status: "ACTIVE" }),
      total({ status: "ACTIVE", lowStockOnly: true }),
      total({ status: "INACTIVE" }),
      caps.requests ? listPartRequestsPage({ status: "REQUESTED", page: 0, size: 1 }, signal).then((r) => r.total) : Promise.resolve(null),   // 승인·반려 기다리는 부품 요청
    ]);
    return { active, short, inactive, requested };
  }, [countVersion, caps.requests]);
  const c = counts.data;
  const refresh = () => { reload(); setCountVersion((v) => v + 1); };
  // 카드를 누르면 그 조건으로. 이미 고른 카드를 다시 누르면 [전체]로 돌아간다 (기술자 화면과 같은 방식)
  const pick = (next) => {
    const same = next.status === status && next.lowStockOnly === lowStockOnly;
    setStatus(same ? "ALL" : next.status);
    setLowStockOnly(same ? false : next.lowStockOnly);
    setPage(0);
  };

  return (
    <>
      {/* 부품별 변동 이력을 보는 동안에는 요약·검색·필터 카드를 숨긴다 (값은 그대로 남아 [← 목록으로] 때 다시 보임) */}
      {!selected && (<>
      <div className="mb-5 grid grid-cols-2 gap-3 sm:gap-4 xl:grid-cols-4">   {/* 모바일에서도 2개씩 (세로로 4개 쌓이면 너무 길다) */}
        <StatCard label="사용가능 부품" value={c ? `${c.active}종` : "…"}
          onClick={() => pick({ status: "ACTIVE", lowStockOnly: false })} active={status === "ACTIVE" && !lowStockOnly} />
        <StatCard label="안전재고미만 부품" value={c ? `${c.short}종` : "…"} tone="text-fixops-warning"
          onClick={() => pick({ status: "ACTIVE", lowStockOnly: true })} active={status === "ACTIVE" && lowStockOnly} />
        <StatCard label="비활성 부품" value={c ? `${c.inactive}종` : "…"} tone="text-fixops-muted"
          onClick={() => pick({ status: "INACTIVE", lowStockOnly: false })} active={status === "INACTIVE" && !lowStockOnly} />
        {caps.requests && <StatCard label="요청 대기" value={c ? `${c.requested}건` : "…"} tone="text-fixops-primary"
          onClick={() => onNavigate("requests")} />}
        
      </div>
      <Card className="mb-5 scroll-mt-4 p-5" ref={top}>
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="grid flex-1 gap-3">
            <div className="flex items-center justify-between gap-3">
              <p className="text-[14px] font-semibold">전체 항목 <span className="text-fixops-muted">{data ? data.totalElements : ""}</span></p>
            </div>
            <div className="flex flex-wrap items-center gap-3">
              {/* 검색창: 화면이 좁으면(lg 미만) 한 줄을 다 차지해 위로 올라가고, 알약·버튼은 그 아래 줄로 (2026-12-15) */}
              <input value={q} onChange={(e) => filter(setQ)(e.target.value)} placeholder="⌕ SKU, 부품명 검색"
                className="h-11 w-full basis-full rounded-[9px] lg:w-auto lg:basis-auto lg:flex-1 lg:min-w-[260px] bg-fixops-background px-4 text-[13px] outline-none focus:ring-2 focus:ring-blue-100" />
              <Pills tall value={status} onChange={filter(setStatus)}
                options={[{ value: "ALL", label: "전체" }, { value: "ACTIVE", label: "사용 가능" }, { value: "INACTIVE", label: "비활성" }]} />
              {/* 안전 재고 미만만: 체크박스 → 켜고 끄는 버튼 (2026-12-15). 켜지면 알약의 선택 모양과 같은 색 */}
              <button type="button" aria-pressed={lowStockOnly} onClick={() => filter(setLowStockOnly)(!lowStockOnly)}
                className={`inline-flex h-11 items-center rounded-full px-4 text-[12px] font-semibold ${lowStockOnly ? "bg-blue-50 text-fixops-primary" : "bg-fixops-background text-fixops-muted hover:text-fixops-text"}`}>
                {lowStockOnly ? "✓ " : ""}안전 재고
              </button>
              {caps.write && <Button className="h-11" onClick={() => onNavigate("receive")}>+ 신규 등록</Button>}
            </div>
          </div>
          
        </div>
      </Card>
      </>)}
      {/* 같은 카드 자리에서 "부품 카드 목록" ↔ "선택한 부품의 변동 이력"을 바꿔 보여 준다 */}
      <Card className="p-3">
        {selected ? (
          <PartHistoryPanel part={selected} onBack={() => setSelected(null)} onChanged={refresh} />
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
    </>
  );
}

