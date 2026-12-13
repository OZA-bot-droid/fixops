import { formatDate } from "../utils/dateTime";

export function WorkCompletionReport({ report, status }) {
  return (
    <section className="grid gap-3 rounded-xl border border-fixops-border p-4">
      <h3 className="font-semibold">작업 보고서</h3>
      {report ? (
        <>
          <div className="text-xs text-fixops-muted">
            완료일: {formatDate(report.completedAt)}
          </div>
          <div className="grid gap-1">
            <h4 className="text-sm font-medium">고장 원인</h4>
            <p className="whitespace-pre-wrap break-words text-sm">{report.failureCause}</p>
          </div>
          <div className="grid gap-1">
            <h4 className="text-sm font-medium">작업 내용</h4>
            <p className="whitespace-pre-wrap break-words text-sm">{report.workContent}</p>
          </div>
        </>
      ) : (
        <p className="text-sm text-fixops-muted">
          {["REPORTED", "ASSIGNED", "IN_PROGRESS"].includes(status)
            ? "작업을 완료하면 작성된 보고서를 확인할 수 있습니다."
            : "등록된 작업 보고서가 없습니다."}
        </p>
      )}
    </section>
  );
}
