import { Button, Card, Field } from "../../components/ui";

// 필터 값은 부모 화면에서 관리하고, 이 컴포넌트는 검색·보기 전환 UI만 담당한다.
function ViewButton({ active, children, onClick, label }) {
  return <button type="button" aria-label={label} aria-pressed={active} onClick={onClick} className={`rounded-lg border px-3 py-2 text-sm font-medium ${active ? "border-fixops-primary bg-blue-50 text-fixops-primary" : "border-fixops-border text-fixops-muted hover:bg-fixops-background"}`}>{children}</button>;
}

export default function AssetSearchFilter({ categories, keyword, onKeywordChange, category, onCategoryChange, status, onStatusChange, view, onViewChange, resultCount, loading, hasFilters, onClear }) {
  return <Card className="grid gap-4 p-5">
    <div className="flex flex-wrap items-end gap-3">
      <div className="min-w-[220px] flex-1"><Field label="설비 검색" placeholder="검색어를 입력하세요" value={keyword} onChange={event => onKeywordChange(event.target.value)} /></div>
      <div className="w-full sm:w-52"><Field label="카테고리" as="select" value={category} onChange={event => onCategoryChange(event.target.value)}><option value="">전체 카테고리</option>{categories.map(name => <option key={name} value={name}>{name}</option>)}</Field></div>
      <div className="w-full sm:w-40"><Field label="상태" as="select" value={status} onChange={event => onStatusChange(event.target.value)}><option value="">전체 상태</option><option value="ACTIVE">활성</option><option value="INACTIVE">비활성</option></Field></div>
      <div className="flex gap-2"><ViewButton active={view === "list"} label="목록 보기" onClick={() => onViewChange("list")}>목록</ViewButton><ViewButton active={view === "card"} label="카드 보기" onClick={() => onViewChange("card")}>카드</ViewButton></div>
    </div>
    <p className="-mt-2 text-xs text-fixops-muted">설비명·코드·카테고리·설치 위치 중 하나로 검색합니다.</p>
    <div className="flex items-center justify-between text-sm text-fixops-muted"><span>검색 결과 {loading ? "—" : `${resultCount}개`}</span>{hasFilters && <Button variant="secondary" className="min-h-8 px-3" onClick={onClear}>검색 조건 초기화</Button>}</div>
  </Card>;
}
