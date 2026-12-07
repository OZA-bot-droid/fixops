import { useEffect, useRef, useState } from "react";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { Alert, Button, EmptyState, StatusBadge } from "../../components/ui";
const SIZE = 20;
const labels = {
  INVALID_ROW: "필수 항목 또는 날짜 오류",
  INVALID_CONTACT: "연락처 형식 오류",
  DUPLICATE_ROW: "중복 입주자 행",
};
const getErrors = async (complexId, jobId, page, size, signal) =>
  unwrap(
    await api.get(`/complexes/${complexId}/roster-imports/${jobId}/errors`, {
      params: { page, size },
      signal,
    }),
  );
export default function RosterErrorsPanel({ complexId, jobId }) {
  const [page, setPage] = useState(0),
    [revision, setRevision] = useState(0);
  const [result, setResult] = useState({
    rows: [],
    total: 0,
    loading: true,
    error: "",
  });
  const [exporting, setExporting] = useState(false),
    [exportError, setExportError] = useState("");
  const exportController = useRef(null);
  useEffect(() => () => exportController.current?.abort(), []);
  useEffect(() => {
    const controller = new AbortController();
    setResult({ rows: [], total: 0, loading: true, error: "" });
    getErrors(complexId, jobId, page, SIZE, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted)
          setResult({ ...data, loading: false, error: "" });
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({
            rows: [],
            total: 0,
            loading: false,
            error: explainError(e),
          });
      });
    return () => controller.abort();
  }, [complexId, jobId, page, revision]);
  async function download() {
    if (exportController.current) return;
    const controller = new AbortController();
    exportController.current = controller;
    setExporting(true);
    setExportError("");
    try {
      const first = await getErrors(
        complexId,
        jobId,
        0,
        100,
        controller.signal,
      );
      const total = Number(first.total);
      if (!Number.isInteger(total) || total < 0 || total > 2000)
        throw new Error("INVALID_RESPONSE");
      const rows = [...first.rows];
      for (let p = 1; p < Math.ceil(total / 100); p++) {
        const data = await getErrors(
          complexId,
          jobId,
          p,
          100,
          controller.signal,
        );
        if (Number(data.total) !== total) throw new Error("INVALID_RESPONSE");
        rows.push(...data.rows);
      }
      if (
        rows.length !== total ||
        new Set(rows.map((r) => r.row_no)).size !== total
      )
        throw new Error("INVALID_RESPONSE");
      if (controller.signal.aborted) return;
      const csv =
        "\uFEFF행 번호,오류 코드,오류 사유\r\n" +
        rows
          .map((r) =>
            [
              Number(r.row_no),
              Object.hasOwn(labels, r.error_code) ? r.error_code : "UNKNOWN",
              labels[r.error_code] || "검증 실패",
            ].join(","),
          )
          .join("\r\n");
      const url = URL.createObjectURL(
        new Blob([csv], { type: "text/csv;charset=utf-8" }),
      );
      const link = document.createElement("a");
      link.href = url;
      link.download = `roster-errors-${jobId}.csv`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (e) {
      if (!controller.signal.aborted) setExportError(explainError(e));
    } finally {
      if (exportController.current === controller)
        exportController.current = null;
      if (!controller.signal.aborted) setExporting(false);
    }
  }
  return (
    <section className="grid gap-4 rounded-xl border border-fixops-border p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">
          전체 오류 행 {result.loading ? "" : `· ${result.total}건`}
        </h3>
        <div className="flex flex-wrap gap-2">
          <Button
            variant="secondary"
            disabled={result.loading || exporting}
            onClick={() => setRevision((v) => v + 1)}
          >
            새로고침
          </Button>
          <Button
            variant="secondary"
            disabled={
              result.loading || !!result.error || !result.total || exporting
            }
            onClick={download}
          >
            {exporting ? "저장 준비 중…" : "오류 목록 CSV 저장"}
          </Button>
        </div>
      </div>
      <p className="text-xs text-fixops-muted">
        전체 명부의 오류 행만 조회합니다. 저장 파일에는 행 번호와 오류 사유만
        포함됩니다.
      </p>
      {result.loading && (
        <p role="status" className="text-sm text-fixops-muted">
          오류 조회 중…
        </p>
      )}
      {result.error && <Alert tone="error">{result.error}</Alert>}
      {exportError && <Alert tone="error">{exportError}</Alert>}
      {!result.loading && !result.error && !result.rows.length && (
        <EmptyState title="오류 행이 없습니다." />
      )}
      {result.rows.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead>
              <tr>
                <th className="p-2">행 번호</th>
                <th className="p-2">검증 상태</th>
                <th className="p-2">오류 사유</th>
              </tr>
            </thead>
            <tbody>
              {result.rows.map((r) => (
                <tr key={r.row_no} className="border-t border-fixops-border">
                  <td className="p-2">{r.row_no}</td>
                  <td className="p-2">
                    <StatusBadge status="INVALID" />
                  </td>
                  <td className="p-2">{labels[r.error_code] || "검증 실패"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <div className="flex items-center justify-between gap-2">
        <Button
          variant="secondary"
          disabled={result.loading || exporting || page === 0}
          onClick={() => setPage((p) => p - 1)}
        >
          이전
        </Button>
        <span className="text-sm">
          {page + 1} / {Math.max(1, Math.ceil(result.total / SIZE))} 페이지
        </span>
        <Button
          variant="secondary"
          disabled={
            result.loading ||
            exporting ||
            !!result.error ||
            (page + 1) * SIZE >= result.total
          }
          onClick={() => setPage((p) => p + 1)}
        >
          다음
        </Button>
      </div>
    </section>
  );
}
