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
import { locationName, memberName } from "../utils/displayNames";
import { NameSearchField } from "./NameSearchField";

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
  const [locationKeyword, setLocationKeyword] = useState("");
  const [technicianKeyword, setTechnicianKeyword] = useState("");
  const [searchError, setSearchError] = useState("");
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

    setSearchError("");

    // 장소 검색 결과 선택 여부
    if (role === "ADMIN" && locationKeyword.trim() && !draft.locationId) {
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
          className="grid items-start gap-3 sm:grid-cols-2 xl:grid-cols-4"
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
          {/* 관리자 장소 이름 검색 */}
          {role === "ADMIN" && (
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

          {/* 기술자 기존 검색 방식 유지 */}
          {role === "TECHNICIAN" && (
            <Field
              label="장소 ID"
              type="number"
              min="1"
              value={draft.locationId}
              onChange={(e) =>
                setDraft((v) => ({
                  ...v,
                  locationId: e.target.value,
                }))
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
