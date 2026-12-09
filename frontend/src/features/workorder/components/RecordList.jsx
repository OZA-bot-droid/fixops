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
    assignedTo: "",
  });
  const [locationKeyword, setLocationKeyword] = useState("");
  const [technicianKeyword, setTechnicianKeyword] = useState("");
  const [searchError, setSearchError] = useState("");
  const [filter, setFilter] = useState({});
  const [page, setPage] = useState(0);
  const params = {
    ...listScope(ctx),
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

    if (query.loading) {
      return;
    }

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

    // 기술자 검색 결과 선택 여부
    if (
      role === "ADMIN" &&
      !report &&
      technicianKeyword.trim() &&
      !draft.assignedTo
    ) {
      setSearchError("검색할 기술자를 선택해 주세요.");

      return;
    }

    const f = {};

    for (const [k, v] of Object.entries(draft)) {
      if (
        v.trim() &&
        (!report || !["priority", "assignedTo"].includes(k)) &&
        (role !== "USER" || ["title", "status"].includes(k)) &&
        (role === "ADMIN" || k !== "assignedTo")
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

  // 기술자 검색 후보
  const technicianOptions = (ctx.members ?? [])
    .filter((item) => item.role === "TECHNICIAN")
    .map((item) => ({
      id: item.member_id,
      label: item.display_name || "이름 확인 불가",
    }));

  return (
    <div className="grid gap-4">
      <Card className="grid gap-4 p-5 sm:p-6">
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
              type="button"
              variant="secondary"
              className="whitespace-nowrap"
              disabled={query.loading}
              onClick={query.reload}
            >
              {query.loading ? "조회 중…" : "새로고침"}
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
          <Alert>
            아직 담당자가 지정되지 않은 신고를 확인할 수 있습니다. 신고 상세에서
            작업지시를 생성하면 본인에게 자동 배정됩니다.
          </Alert>
        )}

        <form
          className="grid items-start gap-3 sm:grid-cols-2 xl:grid-cols-4"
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

          {/* 담당 기술자 ID 검색란 */}
          {!report && role === "ADMIN" && (
            <NameSearchField
              label="담당 기술자 이름"
              placeholder="기술자 이름 검색"
              options={technicianOptions}
              keyword={technicianKeyword}
              value={draft.assignedTo}
              onKeywordChange={setTechnicianKeyword}
              onChange={(value) =>
                setDraft((v) => ({
                  ...v,
                  assignedTo: value,
                }))
              }
              loading={ctx.membersLoading}
              error={ctx.membersError}
            />
          )}

          <div className="flex self-end items-end gap-2">
            <Button type="submit" disabled={query.loading}>
              {query.loading ? "검색 중…" : "검색"}
            </Button>
            <Button
              type="button"
              variant="secondary"
              disabled={query.loading}
              onClick={() => {
                setDraft({
                  title: "",
                  status: "",
                  priority: "",
                  locationId: "",
                  assignedTo: "",
                });
                setFilter({});
                setPage(0);
                setLocationKeyword("");
                setTechnicianKeyword("");
                setSearchError("");
              }}
            >
              초기화
            </Button>
          </div>
        </form>
        {searchError && <Alert tone="error">{searchError}</Alert>}
        <QueryState query={query}>
          {(data) => (
            <>
              <Table
                rows={data.content ?? []}
                columns={report ? reportColumns(ctx) : orderColumns(ctx)}
                onOpen={(r) => onOpen(r.id)}
              />
              <Pager data={data} page={page} setPage={setPage} />
            </>
          )}
        </QueryState>
      </Card>
    </div>
  );
}
