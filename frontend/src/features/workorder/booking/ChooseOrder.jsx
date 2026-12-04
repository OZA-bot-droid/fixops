import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";

import { orders } from "../api/workOrderApi";
import { canBookOrder } from "../utils/bookingPermissions";

import { listScope, assertListScope } from "../utils/queryScope";

import { memberName } from "../utils/displayNames";

import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { Pager } from "../components/Pager";
import { State } from "../components/State";
import { Tabs } from "../components/Tabs";

export function ChooseOrder({ ctx, onChoose, onBack }) {
  const [page, setPage] = useState(0),
    [status, setStatus] = useState("ASSIGNED");

  // 기술자 여부
  const isTechnician = ctx.role === "TECHNICIAN";

  // 작업지시 조회 조건
  const params = {
    ...listScope(ctx),
    status,
    page,
    size: 10,
  };

  // 관리자 전체 작업 / 기술자 본인 배정 작업
  const q = useQuery(
    JSON.stringify([ctx.actor, ctx.role, params]),

    async (s) =>
      assertListScope(await orders.list(isTechnician, params, s), params),
  );

  return (
    <Card className="grid gap-4 p-6">
      <div className="flex items-center justify-between gap-2">
        <h2 className="font-bold">예약 대상 작업지시 선택</h2>

        <Button variant="secondary" onClick={onBack}>
          ← 목록
        </Button>
      </div>

      {/* 역할별 안내 */}
      <Alert>
        {isTechnician
          ? "본인에게 배정된 공용시설 및 공장 작업에 대해 방문 예약을 생성할 수 있습니다."
          : "본인이 직접 등록한 작업지시에 대해 방문 예약을 생성할 수 있습니다."}

        {" 이미 활성 예약이 있는 작업은 추가 예약이 제한됩니다."}
      </Alert>

      {/* 작업지시 상태 선택 */}
      <Tabs
        items={[
          ["ASSIGNED", "배정 완료"],
          ["IN_PROGRESS", "작업 중"],
        ]}
        value={status}
        onChange={(s) => {
          setStatus(s);
          setPage(0);
        }}
      />

      <QueryState query={q}>
        {(data) => (
          <>
            <Table
              rows={(data.content ?? []).filter((w) => canBookOrder(ctx, w))}
              columns={[
                ["작업지시", (w) => w.title],

                [
                  "기술자",
                  (w) => w.assignedToName || memberName(ctx, w.assignedTo),
                ],

                ["예상 소요시간", (w) => `${w.estimatedDurationMinutes}분`],

                ["상태", (w) => <State value={w.status} />],
              ]}
              onOpen={(w) => onChoose(w.id)}
            />

            <Pager data={data} page={page} setPage={setPage} />
          </>
        )}
      </QueryState>
    </Card>
  );
}
