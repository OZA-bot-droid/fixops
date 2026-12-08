import { useEffect, useState } from "react";
import useDialogLifecycle from "../../components/ui/useDialogLifecycle";
import { Alert, Button, Card, StatusBadge } from "../../components/ui";
import { explainError } from "../../api/errors";
import { orders as workOrderApi } from "../workorder/api/workOrderApi";
import AssetWorkHistory from "./AssetWorkHistory";

const statusTabs = [
  ["history", "작업 이력"],
  ["basic", "기본 정보"],
];

// 페이지 응답의 totalElements를 사용해 전체 작업 수를 표시한다.
function countOf(page) {
  return page?.totalElements ?? page?.content?.length ?? 0;
}

function SummaryMetric({ label, value, help }) {
  return (
    <Card className="grid gap-2 p-4">
      <p className="text-sm text-fixops-muted">{label}</p>
      <p className="text-2xl font-bold">{value}</p>
      <p className="text-xs text-fixops-muted">{help}</p>
    </Card>
  );
}

export default function AssetDetailModal({
  open,
  asset,
  locationPath,
  organizationId,
  complexId,
  role,
  writable,
  onClose,
  onEdit,
}) {
  const [tab, setTab] = useState("history");
  const [counts, setCounts] = useState(null);
  const [summaryLoading, setSummaryLoading] = useState(false);
  const [summaryError, setSummaryError] = useState("");
  const [mobileSummaryExpanded, setMobileSummaryExpanded] = useState(false);
  const allowed = role === "ADMIN" || role === "TECHNICIAN";

  useEffect(() => {
    if (!open || !asset || !allowed) {
      setCounts(null);
      setSummaryLoading(false);
      setSummaryError("");
      return;
    }
    const controller = new AbortController();
    setTab("history");
    setSummaryLoading(true);
    setSummaryError("");
    const scope = {
      organizationId,
      ...(complexId != null ? { complexId } : {}),
      assetId: asset.id,
      page: 0,
      size: 1,
    };
    const mine = role === "TECHNICIAN";
    // 전체/상태별 건수를 따로 조회해 누적·미완료·완료 요약을 만든다.
    const getCount = (status) =>
      workOrderApi
        .list(
          mine,
          { ...scope, ...(status ? { status } : {}) },
          controller.signal,
        )
        .then(countOf);
    Promise.all([
      getCount(),
      getCount("REPORTED"),
      getCount("ASSIGNED"),
      getCount("IN_PROGRESS"),
      getCount("COMPLETED"),
    ])
      .then(([total, reported, assigned, inProgress, completed]) => {
        if (!controller.signal.aborted)
          setCounts({
            total,
            incomplete: reported + assigned + inProgress,
            completed,
          });
      })
      .catch((error) => {
        if (!controller.signal.aborted) {
          setCounts(null);
          setSummaryError(explainError(error));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setSummaryLoading(false);
      });
    return () => controller.abort();
  }, [allowed, asset?.id, complexId, open, organizationId, role]);

  const dialogRef = useDialogLifecycle(!!open && !!asset, onClose);

  if (!open || !asset) return null;
  const location = locationPath || `위치 #${asset.locationId}`;
  const amount = (key) =>
    summaryLoading ? "…" : summaryError || !counts ? "—" : counts[key];

  // 전용 팝업 레이아웃으로 공용 컴포넌트에 영향을 주지 않고 내부 내용만 스크롤한다.
  return (
    <div
      role="presentation"
      className="fixed inset-0 z-50 grid place-items-center bg-slate-900/55 p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose?.();
      }}
    >
      <section
        ref={dialogRef}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={asset.name}
        className="flex max-h-[calc(100dvh-2rem)] w-full max-w-5xl flex-col rounded-2xl bg-white p-7 shadow-2xl"
      >
        <header className="flex shrink-0 items-start justify-between gap-3">
          <div>
            <h2 className="text-xl font-bold">{asset.name}</h2>
            <p className="mt-2 text-sm text-fixops-muted">
              {asset.assetCode || "설비코드 없음"} · {location}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="닫기"
            className="text-2xl text-fixops-muted"
          >
            ×
          </button>
        </header>
        <div className="my-4 shrink-0 border-t border-fixops-border sm:my-5" />
        <div className="min-h-0 flex-1 overflow-hidden pr-1">
          <div className="flex h-full min-h-0 flex-col gap-4">
            <div className="flex shrink-0 flex-wrap items-center justify-between gap-3">
              <div>
                <p className="text-sm text-fixops-muted">
                  자산 관리 / 상세 조회
                </p>
                <div className="mt-2">
                  <StatusBadge status={asset.status} />
                </div>
              </div>
              <p className="max-w-2xl whitespace-pre-wrap text-sm text-fixops-muted">
                {asset.description || "상세 위치가 등록되지 않았습니다."}
              </p>
            </div>
            {/* 모바일에서는 작업 건수 요약을 접어 팝업 본문을 짧게 유지한다. */}
            <button
              type="button"
              aria-expanded={mobileSummaryExpanded}
              onClick={() => setMobileSummaryExpanded((value) => !value)}
              className="flex w-full shrink-0 items-center justify-between rounded-xl border border-fixops-border bg-white px-4 py-3 text-left sm:hidden"
            >
              <span>
                <span className="block text-sm font-semibold">
                  작업 건수 요약
                </span>
                <span className="mt-1 block text-xs text-fixops-muted">
                  누적 {amount("total")}건 · 미완료 {amount("incomplete")}건 ·
                  완료 {amount("completed")}건
                </span>
              </span>
              <span className="ml-3 flex shrink-0 items-center gap-2 text-sm text-fixops-muted">
                <span>{mobileSummaryExpanded ? "접기" : "펼치기"}</span>
                <svg
                  aria-hidden="true"
                  viewBox="0 0 16 16"
                  fill="none"
                  className={`h-4 w-4 shrink-0 origin-center transition-transform duration-250 ease-in-out motion-reduce:transition-none ${mobileSummaryExpanded ? "rotate-90" : "rotate-180"}`}
                >
                  <path
                    d="m6 3 5 5-5 5"
                    stroke="currentColor"
                    strokeWidth="1.5"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                  />
                </svg>
              </span>
            </button>
            {/* 모바일에서만 높이를 전환하고, PC에서는 요약이 항상 표시되도록 유지한다. */}
            <div
              className={`grid transition-[grid-template-rows,opacity] duration-250 ease-in-out motion-reduce:transition-none sm:grid-rows-[1fr] sm:opacity-100 ${mobileSummaryExpanded ? "grid-rows-[1fr] opacity-100" : "grid-rows-[0fr] opacity-0"}`}
            >
              <div className="min-h-0 overflow-hidden">
                <div className="grid gap-3 sm:grid-cols-3">
                  <SummaryMetric
                    label="누적 작업"
                    value={amount("total")}
                    help={
                      role === "TECHNICIAN"
                        ? "내게 배정된 작업"
                        : "이 설비에 연결된 작업"
                    }
                  />
                  <SummaryMetric
                    label="미완료 작업"
                    value={amount("incomplete")}
                    help="접수 · 배정 · 진행 중"
                  />
                  <SummaryMetric
                    label="완료 작업"
                    value={amount("completed")}
                    help="완료 처리된 작업"
                  />
                </div>
              </div>
            </div>
            {summaryError && (
              <Alert tone="error">
                작업 건수 요약을 불러오지 못했습니다. {summaryError}
              </Alert>
            )}
            <div className="shrink-0 border-b border-fixops-border">
              <div
                role="tablist"
                aria-label="설비 상세 정보"
                className="flex gap-2 overflow-x-auto"
              >
                {statusTabs.map(([key, label]) => (
                  <button
                    key={key}
                    type="button"
                    role="tab"
                    aria-selected={tab === key}
                    className={`whitespace-nowrap border-b-2 px-4 py-3 text-sm font-semibold ${tab === key ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-text"}`}
                    onClick={() => setTab(key)}
                  >
                    {label}
                  </button>
                ))}
              </div>
            </div>
            <div
              role="tabpanel"
              className={`pr-1 ${tab === "history" ? "min-h-0 flex-1 overflow-hidden" : "overflow-y-auto overscroll-contain"}`}
            >
              {tab === "history" && (
                <div className="flex h-full min-h-0 flex-col gap-4">
                  <div className="shrink-0">
                    <h3 className="font-bold">최근 유지보수 타임라인</h3>
                    <p className="mt-1 text-sm text-fixops-muted">
                      작업지시 등록일 기준으로 최신순 표시합니다.
                    </p>
                  </div>
                  {allowed ? (
                    <AssetWorkHistory
                      key={`${asset.id}:history`}
                      organizationId={organizationId}
                      complexId={complexId}
                      assetId={asset.id}
                      role={role}
                    />
                  ) : (
                    <p className="py-6 text-sm text-fixops-muted">
                      작업 이력은 관리자 또는 현장 기술자 권한으로 확인할 수
                      있습니다.
                    </p>
                  )}
                </div>
              )}
              {tab === "basic" && (
                <div className="grid gap-5 sm:grid-cols-2">
                  <Card className="grid content-start gap-4 p-5">
                    <h3 className="font-bold">기본 정보</h3>
                    <dl className="grid grid-cols-[100px_1fr] gap-3 text-sm">
                      <dt className="text-fixops-muted">설비명</dt>
                      <dd>{asset.name}</dd>
                      <dt className="text-fixops-muted">설비코드</dt>
                      <dd className="break-all">{asset.assetCode || "—"}</dd>
                      <dt className="text-fixops-muted">카테고리</dt>
                      <dd>{asset.categoryName || "미분류"}</dd>
                      <dt className="text-fixops-muted">상태</dt>
                      <dd>
                        <StatusBadge status={asset.status} />
                      </dd>
                    </dl>
                  </Card>
                  <Card className="grid content-start gap-4 p-5">
                    <h3 className="font-bold">설치 정보</h3>
                    <dl className="grid grid-cols-[100px_1fr] gap-3 text-sm">
                      <dt className="text-fixops-muted">설치 위치</dt>
                      <dd>{location}</dd>
                      <dt className="text-fixops-muted">상세 위치</dt>
                      <dd className="whitespace-pre-wrap">
                        {asset.description ||
                          "상세 위치가 등록되지 않았습니다."}
                      </dd>
                    </dl>
                  </Card>
                </div>
              )}
            </div>
          </div>
        </div>
        <div className="mt-4 flex shrink-0 justify-end gap-2 border-t border-fixops-border pt-4 sm:mt-6 sm:pt-5">
          {writable && (
            <Button variant="secondary" onClick={onEdit}>
              설비 수정
            </Button>
          )}
          <Button onClick={onClose}>닫기</Button>
        </div>
      </section>
    </div>
  );
}
