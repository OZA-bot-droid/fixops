import { useState } from "react";
import { Button, Card, Field } from "../../../components/ui";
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
import { locationName, memberName } from "../utils/displayNames";

const titleOf = (row) => (
  <span className="font-semibold text-fixops-text">{row.title}</span>
);
const reportColumns = (ctx) => [
  ["번호", (r) => `#${r.id}`],

  ["신고 제목", titleOf],

  ["장소", (r) => r.locationName || locationName(ctx, r.locationId)],

  ["상태", (r) => <State value={r.status} />],

  [
    "작업지시",
    (r) => (r.workOrderId ? r.workOrderTitle || `#${r.workOrderId}` : "미생성"),
  ],

  ["등록일", (r) => formatDate(r.createdAt)],
];
const orderColumns = (ctx) => [
  ["번호", (r) => `#${r.id}`],

  ["작업지시", titleOf],

  ["장소", (r) => r.locationName || locationName(ctx, r.locationId)],

  [
    "담당 기술자",
    (r) =>
      r.assignedTo
        ? r.assignedToName || memberName(ctx, r.assignedTo)
        : "미배정",
  ],

  ["우선순위", (r) => <State value={r.priority} />],

  ["상태", (r) => <State value={r.status} />],
];
export function RecordList({ kind, ctx, onOpen, onCreate }) {
  const { role } = ctx;
  const mine = role === "USER" || role === "TECHNICIAN";
  const report = kind === "report";
  const [draft, setDraft] = useState({
    title: "",
    status: "",
    priority: "",
    locationId: "",
    assignedTo: "",
  });
  const [filter, setFilter] = useState({});
  const [page, setPage] = useState(0);
  const params = { ...listScope(ctx), ...filter, page, size: 10 };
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
    const f = {};
    for (const [k, v] of Object.entries(draft))
      if (
        v.trim() &&
        (!report || !["priority", "assignedTo"].includes(k)) &&
        (role !== "USER" || ["title", "status"].includes(k)) &&
        (role === "ADMIN" || k !== "assignedTo")
      )
        f[k] = v.trim();
    setPage(0);
    setFilter(f);
  }
  return (
    <div className="grid gap-4">
      <Card className="grid gap-4 p-5 sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-bold">
            {report
              ? mine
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
        <form
          className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4"
          onSubmit={search}
        >
          <Field
            label="제목"
            value={draft.title}
            onChange={(e) => setDraft((v) => ({ ...v, title: e.target.value }))}
            placeholder="제목 검색"
          />
          <Field
            label="상태"
            as="select"
            value={draft.status}
            onChange={(e) =>
              setDraft((v) => ({ ...v, status: e.target.value }))
            }
          >
            <option value="">전체 상태</option>
            {WORK_STATES.map((s) => (
              <option key={s} value={s}>
                {labels[s]}
              </option>
            ))}
          </Field>
          {role !== "USER" && (
            <Field
              label="장소 ID"
              type="number"
              min="1"
              value={draft.locationId}
              onChange={(e) =>
                setDraft((v) => ({ ...v, locationId: e.target.value }))
              }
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
          {!report && role === "ADMIN" && (
            <Field
              label="담당 기술자 ID"
              type="number"
              min="1"
              value={draft.assignedTo}
              onChange={(e) =>
                setDraft((v) => ({ ...v, assignedTo: e.target.value }))
              }
            />
          )}
          <div className="flex items-end gap-2">
            <Button type="submit">검색</Button>
            <Button
              variant="secondary"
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
              }}
            >
              초기화
            </Button>
          </div>
        </form>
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
