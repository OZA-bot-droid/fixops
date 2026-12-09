import { useState } from "react";
import { Button, Card, Field, LinkButton } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { BOOK_STATES, labels } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { formatDate, formatTime } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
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
  ["방문 시작 (KST)", (r) => formatDate(r.startAt)],
  ["종료", (r) => formatDate(r.endAt)],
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
    <div className="grid gap-4">
      <Tabs
        items={[
          ["list", "예약 목록"],
          ["calendar", "예약 캘린더"],
        ]}
        value={mode}
        onChange={setMode}
      />
      {mode === "calendar" ? (
        <Calendar ctx={ctx} onOpen={onOpen} />
      ) : (
        <Card className="grid gap-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h2 className="font-bold">
              {ctx.role === "TECHNICIAN"
                ? "내 방문 일정"
                : ctx.role === "USER"
                  ? "내 요청 예약"
                  : "예약 목록"}
            </h2>

            <div className="flex flex-wrap items-center gap-2">
              <Button
                type="button"
                variant="secondary"
                disabled={q.loading}
                onClick={q.reload}
              >
                {q.loading ? "조회 중…" : "새로고침"}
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
          <form
            className="flex flex-wrap items-end gap-3"
            onSubmit={(e) => {
              e.preventDefault();

              if (q.loading) {
                return;
              }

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

            <Button type="submit" disabled={q.loading}>
              {q.loading ? "검색 중…" : "검색"}
            </Button>
          </form>
          <QueryState query={q}>
            {(data) => (
              <>
                <Table
                  rows={data.content ?? []}
                  columns={cols}
                  onOpen={(r) => onOpen(r.id)}
                />
                <Pager data={data} page={page} setPage={setPage} />
              </>
            )}
          </QueryState>
        </Card>
      )}
    </div>
  );
}
