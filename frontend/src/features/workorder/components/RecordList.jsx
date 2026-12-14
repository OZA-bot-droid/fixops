import { useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import { reports } from "../api/reportApi";
import { orders } from "../api/workOrderApi";
import { WORK_STATES, PRIORITIES, labels } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "./QueryState";
import { Table } from "./Table";
import { AnimatedAccordion } from "./AnimatedAccordion";
import { Pager } from "./Pager";
import { State } from "./State";
import { locationName } from "../utils/displayNames";
import { NameSearchField } from "./NameSearchField";
import { ReportBookingState } from "./ReportBookingState";
import { OrderBookingState } from "./OrderBookingState";

const titleOf = (row) => (
  <span className="font-semibold text-fixops-text">{row.title}</span>
);

const reportColumns = (ctx) => [
  ["번호", (r) => `#${r.id}`],

  ["신고 제목", titleOf],

  ["장소", (r) => r.locationName || locationName(ctx, r.locationId)],

  ["신고 설비", (r) => r.assetId == null ? "—" : (r.assetName || `#${r.assetId}`)],

  ["작업 상태", (r) => <State value={r.status} />],

  // 일반 사용자 및 관리자 신고 목록의 방문 예약 상태
  ...(["USER", "ADMIN"].includes(ctx.role)
    ? [["방문 예약 상태", (r) => <ReportBookingState value={r.bookingState} />]]
    : []),

  ["등록일", (r) => formatDate(r.createdAt)],
];

const orderColumns = (ctx) => [
  ["번호", (r) => `#${r.id}`],

  ["작업지시", titleOf],

  ["장소", (r) => r.locationName || locationName(ctx, r.locationId)],

  ["우선순위", (r) => <State value={r.priority} />],

  ["작업 상태", (r) => <State value={r.status} />],

  // 3-8-5. 관리자 및 기술자의 작업지시 방문 예약 상태
  ["방문 예약 상태", (r) => <OrderBookingState summary={r.bookingSummary} />],
];

// 모바일 목록은 PC 표와 동일한 컬럼을 사용하고 상세 항목만 접어 둔다.
const SUMMARY_LABELS = new Set(["번호", "신고 제목", "작업지시", "작업 상태"]);

function RecordCards({ rows, columns, onOpen, report }) {
  const [expandedId, setExpandedId] = useState(null);
  const detailColumns = columns.filter(([label]) => !SUMMARY_LABELS.has(label));

  return (
    <ul className="grid min-w-0 gap-3" aria-label={report ? "신고 목록" : "작업지시 목록"}>
      {rows.map((row) => (
        <li key={row.id} className="min-w-0">
          <AnimatedAccordion
            expanded={expandedId === row.id}
            onToggle={() => setExpandedId((current) => current === row.id ? null : row.id)}
            summary={
              <span className="grid min-w-0 flex-1 gap-2">
                <span className="flex min-w-0 flex-wrap items-center gap-2">
                  <span className="text-xs text-fixops-muted">#{row.id}</span>
                  <State value={row.status} />
                </span>
                <span className="min-w-0 text-sm [overflow-wrap:anywhere]">
                  {titleOf(row)}
                </span>
              </span>
            }
          >
            <div className="grid min-w-0 gap-3 border-t border-fixops-border p-3">
              <dl className="grid min-w-0 gap-3 text-sm">
                {detailColumns.map(([label, render]) => (
                  <div
                    key={label}
                    className="grid min-w-0 grid-cols-[minmax(0,1fr)_minmax(0,2fr)] items-start gap-2"
                  >
                    <dt className="min-w-0 break-words text-xs font-medium text-fixops-muted">
                      {label}
                    </dt>
                    <dd className="min-w-0 [overflow-wrap:anywhere] [&_span]:whitespace-normal">
                      {render(row)}
                    </dd>
                  </div>
                ))}
              </dl>
              <Button variant="secondary" className="w-full" onClick={() => onOpen(row)}>
                상세 보기 →
              </Button>
            </div>
          </AnimatedAccordion>
        </li>
      ))}
    </ul>
  );
}

export function RecordList({ kind, ctx, onOpen, onCreate }) {
  const { role } = ctx;

  // 현재 신고 목록인지 작업지시 목록인지 구분
  const report = kind === "report";

  // 기술자 신고 접수 목록 여부
  const technicianReport = role === "TECHNICIAN" && report;

  // 일반 사용자는 본인 신고,
  // 기술자는 본인 작업지시만 mine 처리
  const mine = role === "USER" || (role === "TECHNICIAN" && !report);

  const [draft, setDraft] = useState({
    title: "",
    status: "",
    priority: "",
    locationId: "",
  });

  const [locationKeyword, setLocationKeyword] = useState("");
  const [searchError, setSearchError] = useState("");
  const [filter, setFilter] = useState({});
  const [page, setPage] = useState(0);
  const params = {
    ...listScope(ctx),
    ...(report && role === "USER" && ctx.household && ctx.building
      ? { includePublicFacilities: true }
      : {}),
    ...filter,

    // 기술자 신고 목록은 접수 상태로 고정
    ...(technicianReport ? { status: "REPORTED" } : {}),

    page,
    size: 10,
  };

  const query = useQuery(JSON.stringify([kind, role, params]), async (signal) =>
    assertListScope(
      await (report
        ? reports.list(mine, params, signal)
        : orders.list(mine, params, signal)),
      params,
    ),
  );

  function search(e) {
    e.preventDefault();

    setSearchError("");

    // 장소 검색 결과 선택 여부
    if (
      ["ADMIN", "TECHNICIAN"].includes(role) &&
      locationKeyword.trim() &&
      !draft.locationId
    ) {
      setSearchError("검색할 장소를 선택해 주세요.");
      return;
    }

    const f = {};

    for (const [k, v] of Object.entries(draft)) {
      if (
        v.trim() &&
        (!report || k !== "priority") &&
        (role !== "USER" || ["title", "status"].includes(k))
      ) {
        f[k] = v.trim();
      }
    }

    setPage(0);

    setFilter(f);
  }

  // 장소 검색 후보 - 자연수 오름차순 정렬
  const locationOptions = (ctx.locations ?? [])
    .map((item) => ({
      id: item.id,
      label: locationName(ctx, item.id),
    }))
    .sort((a, b) =>
      a.label.localeCompare(b.label, "ko-KR", {
        numeric: true,
        sensitivity: "base",
      }),
    );

  return (
    <div className="grid min-w-0 grid-cols-1 gap-4">
      <Card className="grid min-w-0 grid-cols-1 gap-4 p-4 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-bold">
            {report
              ? technicianReport
                ? "접수 가능한 신고"
                : mine
                  ? "내 신고"
                  : "신고 목록"
              : mine
                ? "내 배정 작업"
                : "작업지시 목록"}
          </h2>
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant="secondary"
              className="whitespace-nowrap"
              onClick={query.reload}
            >
              새로고침
            </Button>

            {onCreate && (
              <Button
                className="whitespace-nowrap text-white!"
                onClick={onCreate}
              >
                + {report ? "신고 등록" : "작업지시 등록"}
              </Button>
            )}
          </div>
        </div>

        {technicianReport && (
          <p className="text-sm text-fixops-muted">
            아직 담당자가 지정되지 않은 신고를 확인할 수 있습니다. 신고 상세에서
            작업지시를 생성하면 본인에게 자동 배정됩니다.
          </p>
        )}
        <form
          className="grid min-w-0 grid-cols-1 items-start gap-3 sm:grid-cols-2 xl:grid-cols-4"
          onSubmit={search}
        >
          <Field
            label="제목"
            value={draft.title}
            onChange={(e) => setDraft((v) => ({ ...v, title: e.target.value }))}
            placeholder="제목 검색"
          />

          {technicianReport ? (
            <Field
              label="상태"
              value="미접수"
              disabled
              className="disabled:bg-fixops-background disabled:text-fixops-muted disabled:cursor-not-allowed disabled:opacity-100"
            />
          ) : (
            <Field
              label="상태"
              as="select"
              value={draft.status}
              onChange={(e) =>
                setDraft((v) => ({
                  ...v,
                  status: e.target.value,
                }))
              }
            >
              <option value="">전체 상태</option>

              {WORK_STATES.map((s) => (
                <option key={s} value={s}>
                  {labels[s]}
                </option>
              ))}
            </Field>
          )}

          {/* 관리자 및 기술자 장소 이름 검색 */}
          {["ADMIN", "TECHNICIAN"].includes(role) && (
            <NameSearchField
              label="장소 이름"
              placeholder="동 번호, 호수, 장소명 검색"
              options={locationOptions}
              keyword={locationKeyword}
              value={draft.locationId}
              onKeywordChange={setLocationKeyword}
              onChange={(value) =>
                setDraft((v) => ({
                  ...v,
                  locationId: value,
                }))
              }
              loading={ctx.locationsLoading}
              error={ctx.locationsError}
            />
          )}

          {!report && (
            <Field
              label="우선순위"
              as="select"
              value={draft.priority}
              onChange={(e) =>
                setDraft((v) => ({ ...v, priority: e.target.value }))
              }
            >
              <option value="">전체</option>
              {PRIORITIES.map((p) => (
                <option key={p} value={p}>
                  {labels[p]}
                </option>
              ))}
            </Field>
          )}

          <div className="flex self-end items-end gap-2">
            <Button type="submit">검색</Button>
            <Button
              variant="secondary"
              onClick={() => {
                setDraft({
                  title: "",
                  status: "",
                  priority: "",
                  locationId: "",
                });

                setFilter({});
                setPage(0);
                setLocationKeyword("");
                setSearchError("");
              }}
            >
              초기화
            </Button>
          </div>
        </form>
        {searchError && <Alert tone="error">{searchError}</Alert>}
        <QueryState query={query}>
          {(data) => {
            const rows = data.content ?? [];
            const columns = report ? reportColumns(ctx) : orderColumns(ctx);
            const openRecord = (r) => onOpen(r.id);

            return (
              <>
                {rows.length > 0 ? (
                  <div className="min-w-0 max-w-full">
                    <div className="lg:hidden">
                      <RecordCards
                        key={JSON.stringify([kind, role, params])}
                        rows={rows}
                        columns={columns}
                        onOpen={openRecord}
                        report={report}
                      />
                    </div>
                    <div className="hidden lg:block">
                      <Table rows={rows} columns={columns} onOpen={openRecord} />
                    </div>
                  </div>
                ) : (
                  <Table rows={rows} columns={columns} onOpen={openRecord} />
                )}
                <Pager data={data} page={page} setPage={setPage} />
              </>
            );
          }}
        </QueryState>
      </Card>
    </div>
  );
}
