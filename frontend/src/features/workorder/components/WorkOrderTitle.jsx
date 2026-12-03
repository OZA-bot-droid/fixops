import { orders } from "../api/workOrderApi";
import { useQuery } from "../hooks/useQuery";
import { inScope } from "../utils/ids";

// 신고 상세에서 연결 작업지시 제목
export function WorkOrderTitle({
  ctx,
  workOrderId,
  title,
  emptyText = "미생성",
}) {
  const enabled = ctx.role === "ADMIN" && workOrderId != null && !title;

  const q = useQuery(
    JSON.stringify([
      "workOrderTitle",
      ctx.actor,
      ctx.scope,
      workOrderId,
      enabled,
    ]),

    async (signal) => {
      if (!enabled) {
        return null;
      }

      const data = await orders.detail(workOrderId, signal);

      if (!inScope(data, ctx.scope)) {
        throw new Error("작업지시 조회 범위가 일치하지 않습니다.");
      }

      return data;
    },
  );

  if (workOrderId == null) {
    return emptyText;
  }

  if (title) {
    return title;
  }

  if (!enabled) {
    return "작업지시 이름 확인 불가";
  }

  if (q.loading) {
    return "작업지시 이름 조회 중…";
  }

  if (q.error) {
    return "작업지시 이름 조회 실패";
  }

  return q.data?.title || "작업지시 이름 확인 불가";
}
