import LinkButton from "../../components/ui/LinkButton";
import { useEffect, useState } from "react";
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

const loadOrganizations = (_page, signal) => myOrgs(signal);
const formatDate = (value) => {
  if (!value) return "—";
  const d = new Date(value);
  return Number.isNaN(d.getTime()) ? "—" : d.toLocaleString("ko-KR");
};
function ApplicationsList({ load }) {
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState({ items: [], loading: true, error: "" });
  useEffect(() => {
    const controller = new AbortController();
    setResult({ items: [], loading: true, error: "" });
    load(0, controller.signal)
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
  }, [load, revision]);
  return (
    <Card className="grid gap-4 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="font-bold">
          조직 개설 신청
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
              {item.name || `조직 #${item.id}`}
            </p>
            <p className="mt-1 text-xs text-fixops-muted">
              신청 #{item.id} · {formatDate(item.created_at ?? item.createdAt)}
            </p>
          </div>
          <StatusBadge status={item.status} />
        </div>
      ))}
    </Card>
  );
}
export default function MyApplicationsPage() {
  const { user } = useAuth();
  return (
    <>
      <PageHeader
        title="내 신청 내역"
        description="조직 개설 신청 내역을 확인하세요."
      />
      <div className="mb-5 flex flex-wrap gap-4 text-sm font-semibold text-fixops-primary">
        {canJoinOrganization(user) && (
          <LinkButton to="/organizations/join">기존 조직 초대 수락</LinkButton>
        )}
        {canApplyOrganization(user) && (
          <LinkButton to="/organizations/apply">새로운 조직 개설</LinkButton>
        )}
      </div>
      <ApplicationsList load={loadOrganizations} />
    </>
  );
}
