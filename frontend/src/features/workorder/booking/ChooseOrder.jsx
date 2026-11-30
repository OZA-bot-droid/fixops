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
        현재 정책상 WorkOrder를 생성한 관리자만 최초 예약을 요청할 수 있습니다.
        활성 예약 여부는 다음 단계에서 확인합니다.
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
