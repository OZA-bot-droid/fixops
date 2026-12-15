import { Alert, Button } from "../../../components/ui";
import { listWorkOrderPartUsages } from "../api/workOrderInventoryApi";
import { useQuery } from "../hooks/useQuery";
import { formatDate } from "../utils/dateTime";
import { summarizeReportPartUsages } from "../utils/reportPartUsages.mjs";

function ReportField({ label, children }) {
  return (
    <div className="min-w-0 border-b border-fixops-border pb-3">
      <dt className="mb-1 text-xs text-fixops-muted">{label}</dt>
      <dd className="whitespace-pre-wrap break-words text-sm font-medium">
        {children}
      </dd>
    </div>
  );
}

function ReportPartUsages({ workOrderId, scope, actor, revision }) {
  const { organizationId, complexId } = scope;
  const query = useQuery(
    JSON.stringify([organizationId, complexId, workOrderId, actor, revision]),
    async (signal) =>
      summarizeReportPartUsages(
        await listWorkOrderPartUsages({ organizationId, complexId }, workOrderId, signal),
        workOrderId,
      ),
  );

  if (query.loading) {
    return <p role="status" className="text-sm text-fixops-muted">사용 부품 내역을 조회하고 있습니다.</p>;
  }
  if (query.error) {
    return (
      <div className="grid gap-2">
        <Alert tone="error">{query.error}</Alert>
        <div>
          <Button variant="secondary" onClick={query.reload}>다시 조회</Button>
        </div>
      </div>
    );
  }
  if (!query.data?.length) {
    return <p className="text-sm text-fixops-muted">사용한 부품이 없습니다.</p>;
  }

  return (
    <ul className="divide-y divide-fixops-border">
      {query.data.map((part) => (
        <li key={part.partId} className="flex min-w-0 items-center justify-between gap-4 py-3 first:pt-1 last:pb-1">
          <div className="min-w-0">
            {part.sku && <p className="break-words text-xs text-fixops-muted">{part.sku}</p>}
            <p className="break-words text-sm font-medium">{part.partName}</p>
          </div>
          <span className="shrink-0 text-sm font-semibold">{part.currentQuantity}개</span>
        </li>
      ))}
    </ul>
  );
}

export function WorkCompletionReport({
  report,
  status,
  workOrderId,
  scope,
  actor,
  revision,
  canReadParts = false,
}) {
  return (
    <section className="grid min-w-0 gap-4">
      {report ? (
        <dl className="grid min-w-0 gap-4">
          <ReportField label="완료일">{formatDate(report.completedAt)}</ReportField>
          <ReportField label="고장 원인">{report.failureCause}</ReportField>
          <ReportField label="작업 내용">{report.workContent}</ReportField>
        </dl>
      ) : (
        <p className="text-sm text-fixops-muted">
          {["REPORTED", "ASSIGNED", "IN_PROGRESS"].includes(status)
            ? "작업을 완료하면 작성된 보고서를 확인할 수 있습니다."
            : "등록된 작업 보고서가 없습니다."}
        </p>
      )}

      {status === "COMPLETED" && (
        <section className="grid min-w-0 gap-2" aria-label="사용 부품 내역">
          <h3 className="text-xs text-fixops-muted">사용 부품 내역</h3>
          {canReadParts ? (
            <ReportPartUsages
              workOrderId={workOrderId}
              scope={scope}
              actor={actor}
              revision={revision}
            />
          ) : (
            <p className="text-sm text-fixops-muted">사용 부품 내역을 조회할 권한이 없습니다.</p>
          )}
        </section>
      )}
    </section>
  );
}
