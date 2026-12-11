const inventoryLabels = {
  search_parts: "부품 및 재고 조회",
  get_part_stock: "개별 부품 재고 조회",
  get_low_stock_parts: "안전재고 미만 부품 조회",
};

export default function RagSources({ sources = [] }) {
  const safe = Array.isArray(sources) ? sources.filter(source => source && typeof source === "object") : [];
  const documents = safe.filter(source => source.kind !== "mcp" && source.filename && source.document_id != null && source.page_number != null);
  const inventory = safe.filter(source => source.kind === "mcp" && source.source_service === "inventory" && Number.isFinite(Date.parse(source.checked_at)));
  if (!documents.length && !inventory.length) return null;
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
      {inventory.length > 0 && (
        <div>
          <p className="mb-2 text-xs font-semibold">업무 데이터 조회 출처</p>
          <ul className="space-y-2">
            {inventory.map(source => (
              <li key={`${source.tool_name}-${source.resource_id}-${source.checked_at}`} className="rounded-lg bg-white px-3 py-2 text-xs">
                <p className="font-medium">{inventoryLabels[source.tool_name] ?? 'Inventory 조회'}</p>
                <p className="text-fixops-muted">Inventory · 조직 단위 · {new Date(source.checked_at).toLocaleString()} (현지 시간)</p>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
