import { useState } from "react";
import { StockBadge } from "../inventoryUi";
import { PartCover } from "../inventoryImages";

/**
 * 부품 카드 격자 (쇼핑몰 검색 결과 형식) — 관리자 부품재고목록, 기술자 부품 사용이 함께 쓴다
 *   휴대폰 2칸 → 작은 태블릿 3칸 → 태블릿 4칸 → PC 5칸 (한 쪽 20개 = PC 에서 5 × 4)
 *   카드: [사진] → SKU → 부품명(2줄까지) → 현재 재고(크게) → 안전 재고 → 상태·분류 배지 → (actions)
 *
 *   onOpen  : 주면 카드(사진·정보)를 눌러 그 부품을 연다 (관리자: 재고 변동 이력)
 *   actions : (part) => 버튼들. 주면 카드 맨 아래에 놓는다 (기술자: [사용] [요청])
 *             버튼 안에 버튼을 넣을 수 없어서, 여는 부분과 버튼 줄을 나눠 둔다
 */
export default function PartGrid({ parts, onOpen, actions, empty = "조건에 맞는 부품이 없습니다." }) {
  if (!parts.length) return <p className="p-8 text-center text-fixops-muted">{empty}</p>;
  return (
    <ul className="grid grid-cols-2 gap-3 p-1 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
      {parts.map((p) => {
        const low = p.status === "ACTIVE" && p.quantity < p.safetyStock;
        const body = (
          <>
            <PartCover part={p} />
            <div className="flex flex-1 flex-col gap-1 p-3">
              <p className="text-[11px] font-semibold text-fixops-muted">{p.sku}</p>
              <p className={`line-clamp-2 min-h-[2.5em] text-[13px] font-medium leading-[1.25] ${onOpen ? "group-hover:text-fixops-primary" : ""}`}>{p.name}</p>
              <p className="mt-1 text-[18px] font-bold leading-none">
                {p.quantity.toLocaleString()}<span className="ml-1 text-[12px] font-semibold text-fixops-muted">{p.unit || "EA"}</span>
              </p>
              <p className={`text-[11px] ${low ? "font-semibold text-amber-700" : "text-fixops-muted"}`}>
                안전 재고 {p.safetyStock}{low && ` · ${p.safetyStock - p.quantity}개 부족`}
              </p>
              <div className="mt-auto flex flex-wrap items-center gap-1.5 pt-2">
                <StockBadge part={p} />
                {p.category && <span className="rounded-full bg-fixops-background px-2.5 py-1 text-[11px] text-fixops-muted">{p.category}</span>}
              </div>
            </div>
          </>
        );
        return (
          <li key={p.id}
            className={`group flex flex-col overflow-hidden rounded-xl border bg-white transition hover:-translate-y-0.5 hover:shadow-md ${p.status === "INACTIVE" ? "opacity-60" : ""} ${low ? "border-amber-200" : "border-fixops-border"}`}>
            {onOpen
              ? <button type="button" onClick={() => onOpen(p)} title="재고 변동 이력 보기" className="flex flex-1 flex-col text-left">{body}</button>
              : <div className="flex flex-1 flex-col">{body}</div>}
            {actions && <div className="flex gap-2 border-t border-fixops-border p-2">{actions(p)}</div>}
          </li>
        );
      })}
    </ul>
  );
}

/**
 * 보기 방식 [카드 | 표] 상태. 마지막으로 고른 방식을 브라우저에 기억한다 (못 쓰는 환경이면 기본값 "카드").
 *   storageKey 를 화면마다 다르게 주면 관리자 목록과 기술자 목록을 따로 기억한다
 */
export function useViewMode(storageKey) {
  const [view, setView] = useState(() => {
    try { return localStorage.getItem(storageKey) === "table" ? "table" : "card"; } catch { return "card"; }
  });
  const change = (v) => {
    setView(v);
    try { localStorage.setItem(storageKey, v); } catch { /* 저장 못 해도 화면은 동작 */ }
  };
  return [view, change];
}

export const VIEW_OPTIONS = [{ value: "card", label: "카드" }, { value: "table", label: "표" }];
