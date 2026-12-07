import { useEffect, useState } from "react";
import { Alert, Button } from "../../components/ui";
import { explainError } from "../../api/errors";
import { orders as workOrderApi } from "../workorder/api/workOrderApi";
import AssetHistoryTimeline from "./AssetHistoryTimeline";

// 권한에 따라 전체 작업 또는 내 작업을 조회하고, 요약 화면에서는 최신 3건만 요청한다.
export default function AssetWorkHistory({ organizationId, complexId, assetId, role, compact = false }) {
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const allowed = role === "ADMIN" || role === "TECHNICIAN";
  const pageSize = compact ? 3 : 10;

  useEffect(() => {
    if (!allowed || assetId == null) {
      setData(null); setError(""); setLoading(false); return;
    }
    const controller = new AbortController();
    setLoading(true); setError("");
    // 요청 전환/컴포넌트 종료 뒤 늦게 도착한 응답이 화면 상태를 덮지 않게 취소한다.
    workOrderApi.list(role === "TECHNICIAN", {
      organizationId,
      ...(complexId != null ? { complexId } : {}),
      assetId,
      page: compact ? 0 : page,
      size: pageSize,
    }, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(e => { if (!controller.signal.aborted) { setData(null); setError(explainError(e)); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [allowed, assetId, compact, complexId, organizationId, page, pageSize, role]);

  if (!allowed) return <p className="text-sm text-fixops-muted">작업 이력은 관리자 또는 현장 기술자 권한으로 확인할 수 있습니다.</p>;
  const workOrders = data?.content ?? [];
  const totalPages = data?.totalPages ?? 0;
  const totalElements = data?.totalElements ?? workOrders.length;

  return <div className={`${compact ? "" : "min-h-0 flex-1 grid-rows-[minmax(0,1fr)_auto]"} grid gap-4`}>
    {loading ? <p role="status" className="py-6 text-sm text-fixops-muted">작업 이력을 불러오는 중…</p>
      : error ? <Alert tone="error">작업 이력을 불러오지 못했습니다. {error}</Alert>
        : <>
          {compact && <p className="text-sm text-fixops-muted">최신 {workOrders.length}건 · 전체 {totalElements}건</p>}
          <AssetHistoryTimeline workOrders={workOrders} scrollable={!compact} />
          {!compact && totalPages > 1 && <div className="flex items-center justify-between border-t border-fixops-border pt-3 text-sm"><span className="text-fixops-muted">총 {totalElements}건 · {page + 1} / {totalPages}페이지</span><div className="flex gap-2"><Button variant="secondary" disabled={page === 0} onClick={() => setPage(value => value - 1)}>이전</Button><Button variant="secondary" disabled={page + 1 >= totalPages} onClick={() => setPage(value => value + 1)}>다음</Button></div></div>}
        </>}
  </div>;
}
