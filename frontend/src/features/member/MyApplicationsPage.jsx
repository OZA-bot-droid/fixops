import LinkButton from "../../components/ui/LinkButton";
import { useEffect, useState } from "react";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import {
  Alert,
  Button,
  Card,
  EmptyState,
  StatusBadge,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
import { myOrgs } from "./memberApi";
import { useAuth } from "./AuthProvider";
import {
  canApplyOrganization,
  canJoinOrganization,
} from "./onboardingPolicy";

const SIZE = 20;
const loadJoins = async (page, signal) =>
  unwrap(
    await api.get("/members/my-applications/joins", {
      params: { page, size: SIZE },
      signal,
    }),
  );
const loadOrganizations = (_page, signal) => myOrgs(signal);
const formatDate = (value) => {
  if (!value) return "—";
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? "—" : d.toLocaleString("ko-KR");
};
function ApplicationsList({ kind, load, paged = true }) {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState({ items: [], loading: true, error: "" });
  useEffect(() => {
    const controller = new AbortController();
    setResult({ items: [], loading: true, error: "" });
    load(page, controller.signal)
      .then((items) => {
        if (!controller.signal.aborted) {
          if (!Array.isArray(items)) throw new Error("INVALID_RESPONSE");
          setResult({ items, loading: false, error: "" });
        }
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({ items: [], loading: false, error: explainError(e) });
      });
    return () => controller.abort();
  }, [load, page, revision]);
  return (
    <Card className="grid gap-4 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="font-bold">
          {kind === "join"
            ? "과거 직접 가입 신청 이력"
            : "조직 개설 신청"}
        </h2>
        <Button
          variant="secondary"
          disabled={result.loading}
          onClick={() => setRevision((v) => v + 1)}
        >
          새로고침
        </Button>
      </div>
      {result.loading && (
        <p role="status" className="text-sm text-fixops-muted">
          신청 내역 조회 중…
        </p>
      )}
      {result.error && <Alert tone="error">{result.error}</Alert>}
      {!result.loading && !result.error && !result.items.length && (
        <EmptyState title="신청 내역이 없습니다." />
      )}
      {result.items.map((item) => (
        <div
          key={item.id}
          className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border py-3"
        >
          <div className="min-w-0">
            <p className="break-all font-semibold">
              {kind === "join"
                ? item.organization_name
                : item.name || `조직 #${item.id}`}
            </p>
            <p className="mt-1 text-xs text-fixops-muted">
              신청 #{item.id} · {formatDate(item.created_at ?? item.createdAt)}
            </p>
          </div>
          <StatusBadge status={item.status} />
        </div>
      ))}
      {paged && (
        <div className="flex items-center justify-between gap-2">
          <Button
            variant="secondary"
            disabled={result.loading || page === 0}
            onClick={() => setPage((p) => p - 1)}
          >
            이전
          </Button>
          <span className="text-sm">{page + 1} 페이지</span>
          <Button
            variant="secondary"
            disabled={
              result.loading || !!result.error || result.items.length < SIZE
            }
            onClick={() => setPage((p) => p + 1)}
          >
            다음
          </Button>
        </div>
      )}
    </Card>
  );
}
export default function MyApplicationsPage() {
  const { user } = useAuth();
  const [tab, setTab] = useState("organization");
  const tabs = [
    { id: "organization", label: "조직 개설" },
    { id: "join", label: "과거 가입 신청" },
  ];
  return (
    <>
      <PageHeader
        title="내 신청 내역"
        description="조직 개설 신청과 과거 직접 가입 이력을 확인하세요. 신규 가입은 초대 코드로만 진행합니다."
      />
      <div
        className="mb-5 flex flex-wrap gap-2"
        role="group"
        aria-label="신청 유형"
      >
        {tabs.map((t) => (
          <Button
            key={t.id}
            variant={tab === t.id ? "primary" : "secondary"}
            aria-pressed={tab === t.id}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </Button>
        ))}
      </div>
      <div className="mb-5 flex flex-wrap gap-4 text-sm font-semibold text-fixops-primary">
        {canJoinOrganization(user) && (
          <LinkButton to="/organizations/join">기존 조직 초대 수락</LinkButton>
        )}
        {canApplyOrganization(user) && (
          <LinkButton to="/organizations/apply">새로운 조직 개설</LinkButton>
        )}
      </div>
      {tab === "join" ? (
        <><Alert>과거 직접 가입 신청의 조회 전용 이력입니다. 새로운 가입 신청이나 초대 수락 상태는 여기에 표시되지 않습니다.</Alert><ApplicationsList key="join" kind="join" load={loadJoins} /></>
      ) : (
        <ApplicationsList
          key="organization"
          kind="organization"
          load={loadOrganizations}
          paged={false}
        />
      )}
    </>
  );
}
