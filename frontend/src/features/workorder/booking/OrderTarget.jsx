import { Alert, Button, Card } from "../../../components/ui";
import { orders } from "../api/workOrderApi";
import { ACTIVE } from "../utils/constants";
import { inScope, sameId } from "../utils/ids";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";

export function OrderTarget({ ctx, id, children, onOpen }) {
  const q = useQuery(`order:${id}`, async (s) => {
    const w = await orders.detail(id, s);
    if (!inScope(w, ctx.scope) || !sameId(w.reportedBy, ctx.actor))
      throw new Error(
        "현재 업무 범위에서 예약을 요청할 수 없는 작업지시입니다.",
      );
    const history = await orders.schedules(id, s);
    return { w, active: history.find((r) => ACTIVE.includes(r.status)) };
  });
  return (
    <QueryState query={q}>
      {({ w, active }) =>
        active ? (
          <Card className="grid gap-3 p-6">
            <Alert>이미 활성 예약이 있습니다.</Alert>
            <Button onClick={() => onOpen(active.id)}>예약 상세 보기</Button>
          </Card>
        ) : !w.assignedTo || !["ASSIGNED", "IN_PROGRESS"].includes(w.status) ? (
          <Alert>기술자가 배정된 작업만 방문 예약을 요청할 수 있습니다.</Alert>
        ) : (
          children(w)
        )
      }
    </QueryState>
  );
}
