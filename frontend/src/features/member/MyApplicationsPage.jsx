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
import { myResidentEnrollments } from "./residentApi";
import { myOrgs } from "./memberApi";
import { useAuth } from "./AuthProvider";
import {
  canApplyOrganization,
  canEnrollResident,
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
const loadResidents = (page, signal) =>
  myResidentEnrollments(page, SIZE, signal);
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
            ? "조직 가입 신청"
            : kind === "resident"
              ? "주민 등록 신청"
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
                : kind === "resident"
                  ? `단지 #${item.complex_id} · ${item.building_no || "—"}동 ${item.unit_no || "—"}호`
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
  const [tab, setTab] = useState("join");
  const tabs = [
    { id: "join", label: "조직 가입" },
    { id: "resident", label: "주민 등록" },
    { id: "organization", label: "조직 개설" },
  ];
  return (
    <>
      <PageHeader
        title="내 신청 내역"
        description="조직 가입, 주민 등록, 조직 개설 신청의 진행 상태를 확인하세요."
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
          <LinkButton to="/organizations/join">조직 가입·초대 수락</LinkButton>
        )}
        {canEnrollResident(user) && (
          <LinkButton to="/residents/enroll">주민 등록</LinkButton>
        )}
        {canApplyOrganization(user) && (
          <LinkButton to="/organizations/apply">서비스 도입 신청</LinkButton>
        )}
      </div>
      {tab === "join" ? (
        <ApplicationsList key="join" kind="join" load={loadJoins} />
      ) : tab === "resident" ? (
        <ApplicationsList key="resident" kind="resident" load={loadResidents} />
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
