import TabTransition from "../../../components/ui/TabTransition";
import { useState, useSyncExternalStore } from "react";
import Icon from "../../../components/ui/Icon";
import { Button, Card, Field, LinkButton } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { BOOK_STATES, labels } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { formatDate, formatTime } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { AnimatedAccordion } from "../components/AnimatedAccordion";
import { Pager } from "../components/Pager";
import { State } from "../components/State";
import { Tabs } from "../components/Tabs";
import { Calendar } from "./Calendar";

const cols = [
  ["예약 번호", (r) => `#${r.id}`],
  [
    "작업지시",
    (r) => (
      <span className="font-semibold">
        {r.workOrderTitle || `#${r.workOrderId}`}
      </span>
    ),
  ],
  ["방문 시작", (r) => formatDate(r.startAt)],
  ["방문 종료", (r) => formatDate(r.endAt)],
  [
    "상태",
    (r) => {
      // 확정 예약의 일정 경고 표시
      if (r.status === "CONFIRMED") {
        // 1. 예정 시간 초과
        if (r.overdue) {
          return (
            <span className="inline-flex whitespace-nowrap rounded-full bg-red-100 px-3 py-1 text-xs font-semibold text-red-700">
              예정 시간 초과
            </span>
          );
        }

        // 2. 방문 지연 가능
        if (r.delayRisk) {
          return (
            <span className="inline-flex whitespace-nowrap rounded-full bg-orange-100 px-3 py-1 text-xs font-semibold text-orange-800">
              방문 지연 가능
            </span>
          );
        }
      }

      // 3. 기존 예약 상태 표시
      return <State value={r.status} />;
    },
  ],
];
// 모바일에서는 검색 폼을 접어 두고 PC에서는 기존 폼을 그대로 표시한다.
const DESKTOP_QUERY = "(min-width: 64rem)";

function subscribeViewport(onChange) {
  const media = window.matchMedia(DESKTOP_QUERY);
  media.addEventListener("change", onChange);
  return () => media.removeEventListener("change", onChange);
}

function BookingSearchAccordion({ activeCount, children }) {
  const desktop = useSyncExternalStore(
    subscribeViewport,
    () => window.matchMedia(DESKTOP_QUERY).matches,
    () => false,
  );
  const [expanded, setExpanded] = useState(false);

  if (desktop) return children;

  return (
    <AnimatedAccordion
      expanded={expanded}
      onToggle={() => setExpanded((current) => !current)}
      summary={
        <span className="flex min-w-0 flex-1 items-center gap-3">
          <Icon
            name="search"
            size={16}
            className="shrink-0 text-fixops-muted"
          />
          <span className="flex-1 text-sm font-semibold">검색 조건</span>
          {activeCount > 0 && (
            <span className="text-xs text-fixops-muted">
              적용 {activeCount}개
            </span>
          )}
        </span>
      }
    >
      <div className="min-w-0 border-t border-fixops-border p-3">
        {children}
      </div>
    </AnimatedAccordion>
  );
}

// PC 표와 동일한 날짜, 상태 및 지연 경고 렌더러를 사용한다.
function BookingCards({ rows, onOpen }) {
  const [expandedId, setExpandedId] = useState(null);
  const [, renderNumber] = cols[0];
  const [, renderTitle] = cols[1];
  const [startLabel, renderStart] = cols[2];
  const [endLabel, renderEnd] = cols[3];
  const [, renderStatus] = cols[4];

  return (
    <ul className="grid min-w-0 gap-3" aria-label="예약 목록">
      {rows.map((row) => (
        <li key={row.id} className="min-w-0">
          <AnimatedAccordion
            expanded={expandedId === row.id}
            onToggle={() =>
              setExpandedId((current) => (current === row.id ? null : row.id))
            }
            summary={
              <span className="grid min-w-0 flex-1 gap-2">
                <span className="flex min-w-0 flex-wrap items-center gap-2">
                  <span className="text-xs text-fixops-muted">
                    {renderNumber(row)}
                  </span>
                  {renderStatus(row)}
                </span>
                <span className="min-w-0 text-sm [overflow-wrap:anywhere]">
                  {renderTitle(row)}
                </span>
                {/* <span className="min-w-0 text-xs text-fixops-muted [overflow-wrap:anywhere]">
                  {startLabel} · {renderStart(row)}
                </span> */}
              </span>
            }
          >
            <div className="grid min-w-0 gap-3 border-t border-fixops-border p-3">
              <dl className="grid min-w-0 grid-cols-[minmax(0,1fr)_minmax(0,2fr)] items-start gap-2 text-sm">
                {/* 방문 시작 */}
                <dt className="text-xs font-medium text-fixops-muted">
                  {startLabel}
                </dt>
                <dd className="min-w-0 [overflow-wrap:anywhere]">
                  {renderStart(row)}
                </dd>

                {/* 방문 종료 */}
                <dt className="text-xs font-medium text-fixops-muted">
                  {endLabel}
                </dt>
                <dd className="min-w-0 [overflow-wrap:anywhere]">
                  {renderEnd(row)}
                </dd>
              </dl>
              <Button
                variant="secondary"
                className="w-full"
                onClick={() => onOpen(row.id)}
              >
                상세 보기 →
              </Button>
            </div>
          </AnimatedAccordion>
        </li>
      ))}
    </ul>
  );
}

export function BookingList({ ctx, onOpen, onCreate }) {
  const [status, setStatus] = useState(""),
    [draft, setDraft] = useState(""),
    [page, setPage] = useState(0),
    [mode, setMode] = useState("list"),
    [sort, setSort] = useState("createdAt,desc");

  const params = {
    ...listScope(ctx),
    ...(status ? { status } : {}),
    page,
    size: 10,
    sort,
  };

  const q = useQuery(JSON.stringify([ctx.role, params]), async (s) =>
    assertListScope(await bookings.list(ctx.role, params, s), params),
  );
  return (
    <div className="grid min-w-0 grid-cols-1 gap-4">
      <Tabs
        items={[
          ["list", "예약 목록"],
          ["calendar", "예약 캘린더"],
        ]}
        value={mode}
        onChange={setMode}
      />
      <TabTransition value={mode}>
        {mode === "calendar" ? (
          <Calendar ctx={ctx} onOpen={onOpen} />
        ) : (
          <Card className="grid min-w-0 grid-cols-1 gap-4 p-4 sm:p-6">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <h2 className="font-bold">
                {ctx.role === "TECHNICIAN"
                  ? "내 방문 일정"
                  : ctx.role === "USER"
                    ? "내 요청 예약"
                    : "예약 목록"}
              </h2>

              <div className="flex flex-wrap items-center gap-2">
                <Button variant="secondary" onClick={q.reload}>
                  새로고침
                </Button>

                {onCreate && ["ADMIN", "TECHNICIAN"].includes(ctx.role) && (
                  <Button onClick={onCreate} className="whitespace-nowrap">
                    + 방문 예약
                  </Button>
                )}

                {ctx.role === "USER" && !ctx.household && (
                  <LinkButton
                    to="/workorder"
                    variant="primary"
                    arrow={false}
                    className="whitespace-nowrap"
                  >
                    예약 요청
                  </LinkButton>
                )}
              </div>
            </div>
            <BookingSearchAccordion
              activeCount={
                Number(Boolean(status)) + Number(sort !== "createdAt,desc")
              }
            >
              <form
                className="grid min-w-0 grid-cols-1 gap-3 lg:flex lg:flex-wrap lg:items-end"
                onSubmit={(e) => {
                  e.preventDefault();
                  setStatus(draft);
                  setPage(0);
                }}
              >
                <Field
                  label="예약 상태"
                  as="select"
                  value={draft}
                  onChange={(e) => setDraft(e.target.value)}
                >
                  <option value="">전체 상태</option>
                  {BOOK_STATES.map((s) => (
                    <option key={s} value={s}>
                      {labels[s]}
                    </option>
                  ))}
                </Field>
                <Field
                  label="정렬"
                  as="select"
                  value={sort}
                  onChange={(e) => {
                    setSort(e.target.value);
                    setPage(0);
                  }}
                >
                  <option value="createdAt,desc">최신순</option>

                  <option value="createdAt,asc">오래된 순</option>

                  <option value="startAt,asc">방문 예정일 빠른 순</option>

                  <option value="startAt,desc">방문 예정일 늦은 순</option>
                </Field>

                <Button type="submit">검색</Button>
              </form>
            </BookingSearchAccordion>
            <QueryState query={q}>
              {(data) => {
                const rows = data.content ?? [];
                return (
                  <>
                    {rows.length > 0 ? (
                      <div className="min-w-0 max-w-full">
                        <div className="lg:hidden">
                          <BookingCards
                            key={JSON.stringify([ctx.role, params])}
                            rows={rows}
                            onOpen={onOpen}
                          />
                        </div>
                        <div className="hidden lg:block">
                          <Table
                            rows={rows}
                            columns={cols}
                            onOpen={(r) => onOpen(r.id)}
                          />
                        </div>
                      </div>
                    ) : (
                      <Table
                        rows={rows}
                        columns={cols}
                        onOpen={(r) => onOpen(r.id)}
                      />
                    )}
                    <Pager data={data} page={page} setPage={setPage} />
                  </>
                );
              }}
            </QueryState>
          </Card>
        )}
      </TabTransition>
    </div>
  );
}
