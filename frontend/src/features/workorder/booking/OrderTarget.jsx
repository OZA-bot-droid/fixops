import { Alert, Button, Card } from "../../../components/ui";

import { orders } from "../api/workOrderApi";

import { ACTIVE } from "../utils/constants";
import { canBookOrder } from "../utils/bookingPermissions";

import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";

export function OrderTarget({ ctx, id, children, onOpen }) {
  const q = useQuery(
    JSON.stringify(["order", id, ctx.actor, ctx.role, ctx.scope]),

    async (s) => {
      // 1. 작업지시 상세 조회
      const w = await orders.detail(id, s);

      // 2. 예약 가능 권한 및 상태 검증
      if (!canBookOrder(ctx, w)) {
        throw new Error(
          "해당 작업지시의 방문 예약 권한이 없거나 예약 가능한 상태가 아닙니다.",
        );
      }

      // 3. 연결된 예약 이력 조회
      const history = await orders.schedules(id, s);

      // 4. 활성 예약 존재 여부 확인
      const active = history.find((r) => ACTIVE.includes(r.status));

      return {
        w,
        active,
      };
    },
  );

  return (
    <QueryState query={q}>
      {({ w, active }) =>
        active ? (
          <Card className="grid gap-3 p-6">
            <Alert>이미 등록된 활성 방문 예약이 있습니다.</Alert>

            <Button onClick={() => onOpen(active.id)}>예약 상세 보기</Button>
          </Card>
        ) : (
          // 활성 예약이 없으면 예약 화면 표시
          children(w)
        )
      }
    </QueryState>
  );
}
