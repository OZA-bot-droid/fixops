const serviceLabels = {
  inventory: "Inventory (부품·재고)",
  asset: "Asset (설비)",
  workorder: "WorkOrder (작업지시·예약)",
};

const toolLabels = {
  search_parts: "부품 및 재고 조회",
  get_part_stock: "개별 부품 재고 조회",
  get_low_stock_parts: "안전재고 미만 부품 조회",
  get_asset_info: "개별 설비 정보 조회",
  search_assets: "설비 검색",
  search_work_orders: "작업지시 검색",
  get_my_work_orders: "담당 작업지시 조회",
  get_work_order: "작업지시 상세 조회",
  get_available_slots: "방문 가능 시간 조회",
};

const scopeLabels = {
  organization: "조직 단위",
  complex: "단지 단위",
};

const checkedAtFormatter = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  hour12: false,
});

export default function RagSources({ sources = [] }) {
  const safe = Array.isArray(sources) ? sources.filter(source => source && typeof source === "object") : [];
  const documents = safe.filter(source => source.kind !== "mcp" && source.filename && source.document_id != null && source.page_number != null);
  // 내부 권한 Marker와 알 수 없는 Service는 화면에 노출하지 않는다.
  const business = safe.filter(source =>
    source.kind === "mcp" &&
    Object.hasOwn(serviceLabels, source.source_service) &&
    Object.hasOwn(scopeLabels, source.visibility) &&
    typeof source.checked_at === "string" &&
    Number.isFinite(Date.parse(source.checked_at))
  );

  if (!documents.length && !business.length) return null;
  return (
    <div className="mt-3 space-y-3 border-t border-fixops-border pt-3">
      {documents.length > 0 && (
        <div>
          <p className="mb-2 text-xs font-semibold">참고 문서</p>
          <ul className="space-y-2">
            {documents.map(source => (
              <li key={`${source.document_id}-${source.page_number}`} className="rounded-lg bg-white px-3 py-2 text-xs">
                <p className="break-all font-medium">{source.filename}</p>
                <p className="text-fixops-muted">{source.page_number}페이지</p>
              </li>
            ))}
          </ul>
        </div>
      )}
      {business.length > 0 && (
        <div>
          <p className="mb-2 text-xs font-semibold">업무 데이터 조회 출처</p>
          <ul className="space-y-2">
            {business.map(source => (
              <li
                key={`${source.source_service}-${source.tool_name}-${source.resource_id}-${source.checked_at}`}
                title={`조회 시각: ${checkedAtFormatter.format(new Date(source.checked_at))} (KST)`}
                className="rounded-lg bg-white px-3 py-2 text-xs"
              >
                <p className="font-medium">{Object.hasOwn(toolLabels, source.tool_name) ? toolLabels[source.tool_name] : "업무 데이터 조회"}</p>
                <p className="text-fixops-muted">{serviceLabels[source.source_service]} · {scopeLabels[source.visibility]}</p>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
