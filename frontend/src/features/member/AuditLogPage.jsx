import { useEffect, useState } from "react";
import { useOrganization } from "./OrganizationProvider";
import { loadAuditLogs } from "./adminQueryApi";
import { explainError } from "../../api/errors";
import { Alert, Button, Card, Field, EmptyState } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";

const operations = {
  JOIN_REQUEST: "가입 신청",
  JOIN_DECISION: "가입 심사",
  INVITATION_CREATE: "구성원 초대",
  INVITATION_ACCEPT: "초대 수락",
  MEMBER_ROLE_CHANGE: "역할 변경",
  ADMIN_PERMISSION_REPLACE: "위임 관리자 권한 변경",
  ADMIN_DELEGATION_REVOKE: "위임 관리자 권한 회수",
  ADMIN_OWNER_TRANSFER: "대표 관리자 이전",
  MEMBER_DEACTIVATE: "구성원 비활성화",
  COMPLEX_APPLY: "단지 관리 신청",
  COMPLEX_DECISION: "단지 심사",
  COMPLEX_ACCESS_GRANT: "단지 권한 부여",
  COMPLEX_ACCESS_REVOKE: "단지 권한 회수",
  ROSTER_COMMIT: "명부 반영",
  ROSTER_MANUAL_CREATE: "입주자 명부 직접 등록",
  RESIDENT_MANUAL_MOVE_OUT: "입주자 명부 퇴거",
  HOUSEHOLD_GENERATE: "세대 계정 생성",
  HOUSEHOLD_ACTIVATION_ISSUE: "세대 활성화 코드 발급",
  HOUSEHOLD_ACTIVATE: "세대 계정 활성화",
  HOUSEHOLD_RESET: "세대 계정 초기화",
};
const states = {
  ACTIVE: "활성",
  INACTIVE: "비활성",
  ADMIN: "관리자",
  TECHNICIAN: "기술자",
  USER: "일반 사용자",
  PENDING_APPROVAL: "승인 대기",
  APPROVED: "승인",
  REJECTED: "반려",
  PREVIEW: "확정 대기",
  COMPLETE: "반영 완료",
  ISSUED: "발급",
  REVOKED: "회수",
  ACTIVE_UNLINKED: "활성 명부",
  ACTIVE_LINKED: "활성 연결",
  MOVED_OUT: "퇴거",
  VACANT: "공실",
  PENDING_ACTIVATION: "활성화 대기",
};
const types = {
  membership: "구성원",
  complex: "단지",
  roster_entry: "입주자 명부",
  roster_import: "명부 작업",
  household: "세대 계정",
};
const date = (value) =>
  value
    ? new Date(value).toLocaleString("ko-KR", { timeZone: "Asia/Seoul" })
    : "—";
const state = (value) => (value == null ? "—" : states[value] || String(value));
export default function AuditLogPage() {
  const { activeOrganizationId: orgId, activeOrganizationName } =
    useOrganization();
  const [operation, setOperation] = useState("");
  const [days, setDays] = useState("30");
  const [query, setQuery] = useState({
    operation: "",
    days: 30,
    page: 0,
    size: 20,
    revision: 0,
  });
  const [result, setResult] = useState({
    items: [],
    hasNext: false,
    loading: true,
    error: "",
  });
  useEffect(() => {
    if (orgId == null) return;
    const controller = new AbortController();
    setResult({ items: [], hasNext: false, loading: true, error: "" });
    const { revision, ...params } = query;
    loadAuditLogs(orgId, params, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted)
          setResult({ ...data, loading: false, error: "" });
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({
            items: [],
            hasNext: false,
            loading: false,
            error: explainError(e),
          });
      });
    return () => controller.abort();
  }, [orgId, query]);
  function apply(e) {
    e.preventDefault();
    setQuery((q) => ({
      ...q,
      operation,
      days: Number(days),
      page: 0,
      revision: q.revision + 1,
    }));
  }
  return (
    <>
      <PageHeader
        title="권한 변경 감사 로그"
        description={activeOrganizationName || "업무 조직"}
      />
      <Card className="grid gap-5 p-6">
        <Alert>
          선택 조직의 구성원 기록과 현재 관리 권한이 있는 단지의 기록만
          표시합니다. 플랫폼 전역 및 권한이 없는 단지의 기록은 포함되지
          않습니다.
        </Alert>
        <form
          className="grid items-end gap-3 sm:grid-cols-2 xl:grid-cols-[1fr_1fr_auto_auto]"
          onSubmit={apply}
        >
          <Field
            label="이벤트 유형"
            as="select"
            value={operation}
            onChange={(e) => setOperation(e.target.value)}
          >
            <option value="">전체 이벤트</option>
            {Object.entries(operations)
              .filter(
                ([key]) => key !== "JOIN_REQUEST" && key !== "JOIN_DECISION",
              )
              .map(([key, label]) => (
                <option key={key} value={key}>
                  {label}
                </option>
              ))}
          </Field>
          <Field
            label="조회 기간"
            as="select"
            value={days}
            onChange={(e) => setDays(e.target.value)}
          >
            {[
              [7, "최근 7일"],
              [30, "최근 30일"],
              [90, "최근 90일"],
              [0, "전체 기간"],
            ].map(([v, l]) => (
              <option key={v} value={v}>
                {l}
              </option>
            ))}
          </Field>
          <Button type="submit">조회</Button>
          <Button
            variant="secondary"
            onClick={() => {
              setOperation("");
              setDays("30");
              setQuery((q) => ({
                ...q,
                operation: "",
                days: 30,
                page: 0,
                revision: q.revision + 1,
              }));
            }}
          >
            조건 초기화
          </Button>
        </form>
        <div className="flex items-center justify-between gap-3">
          <h2 className="font-bold">감사 기록</h2>
          <Button
            variant="secondary"
            disabled={result.loading}
            onClick={() =>
              setQuery((q) => ({ ...q, revision: q.revision + 1 }))
            }
          >
            새로고침
          </Button>
        </div>
        {result.loading ? (
          <p role="status" className="text-sm text-fixops-muted">
            조회 중…
          </p>
        ) : result.error ? (
          <Alert tone="error">{result.error}</Alert>
        ) : !result.items.length ? (
          <EmptyState
            title="조회된 감사 기록이 없습니다."
            message="조회 기간 또는 이벤트 유형을 변경해 주세요."
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-[13px]">
              <thead>
                <tr className="bg-fixops-background text-fixops-muted">
                  {[
                    "발생 일시 (KST)",
                    "이벤트",
                    "처리자",
                    "대상",
                    "변경 전",
                    "변경 후",
                  ].map((t) => (
                    <th
                      key={t}
                      scope="col"
                      className="whitespace-nowrap px-4 py-3 font-semibold"
                    >
                      {t}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {result.items.map((row) => (
                  <tr key={row.id} className="border-b border-fixops-border">
                    <td className="whitespace-nowrap px-4 py-3">
                      {date(row.occurred_at)}
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-semibold">
                        {operations[row.operation] || row.operation}
                      </p>
                      <p className="text-xs text-fixops-muted">
                        {row.operation}
                      </p>
                    </td>
                    <td className="px-4 py-3">
                      {row.actor_name || `회원 #${row.actor_id}`}
                    </td>
                    <td className="px-4 py-3">
                      {row.operation === "HOUSEHOLD_GENERATE"
                        ? "단지"
                        : types[row.target_type] || row.target_type}{" "}
                      #{row.target_id}
                    </td>
                    <td className="px-4 py-3">{state(row.before_state)}</td>
                    <td className="px-4 py-3">{state(row.after_state)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div className="flex items-center justify-between gap-2">
          <Button
            variant="secondary"
            disabled={result.loading || query.page === 0}
            onClick={() => setQuery((q) => ({ ...q, page: q.page - 1 }))}
          >
            이전
          </Button>
          <span className="text-sm">{query.page + 1} 페이지</span>
          <Button
            variant="secondary"
            disabled={result.loading || !result.hasNext}
            onClick={() => setQuery((q) => ({ ...q, page: q.page + 1 }))}
          >
            다음
          </Button>
        </div>
      </Card>
    </>
  );
}
