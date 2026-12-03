import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { orders } from "../api/workOrderApi";
import { inScope, sameId } from "../utils/ids";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { Table } from "../components/Table";
import { Pager } from "../components/Pager";
import { State } from "../components/State";
import { Tabs } from "../components/Tabs";

export function ChooseOrder({ ctx, onChoose, onBack }) {
  const [page, setPage] = useState(0),
    [status, setStatus] = useState("ASSIGNED");
  const q = useQuery(JSON.stringify([ctx.scope, page, status]), (s) =>
    orders.list(false, { ...ctx.scope, status, page, size: 10 }, s),
  );
  return (
    <Card className="grid gap-4 p-6">
      <div className="flex items-center justify-between gap-2">
        <h2 className="font-bold">예약 대상 작업지시 선택</h2>
        <Button variant="secondary" onClick={onBack}>
          ← 목록
        </Button>
      </div>
      <Alert>
        본인이 등록한 작업지시에 대해 방문 예약을 생성할 수 있습니다. 이미
        확정된 예약이 있는 경우 추가 예약이 제한됩니다.
      </Alert>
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
              rows={(data.content ?? []).filter(
                (w) =>
                  inScope(w, ctx.scope) &&
                  sameId(w.reportedBy, ctx.actor) &&
                  w.assignedTo,
              )}
              columns={[
                ["작업지시", (w) => w.title],
                ["기술자", (w) => `#${w.assignedTo}`],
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
