import { labels } from "../workorder/utils/constants";
import { formatDate } from "../workorder/utils/dateTime";

// 작업 설명 대신 제목·상태·등록일·우선순위를 시간순으로 간결하게 보여준다.
export default function AssetHistoryTimeline({ workOrders, scrollable = false }) {
  if (!workOrders.length) return <p className="py-6 text-sm text-fixops-muted">연결된 작업 이력이 없습니다.</p>;
  // 상세 화면에서는 타임라인 자체를 스크롤해 아래 페이지 이동 컨트롤과 구분한다.
  // 상세 팝업에서는 약 5개 항목 높이까지만 보이고, 나머지는 타임라인 안에서 스크롤한다.
  const scrollClass = scrollable ? "max-h-[360px] overflow-y-auto overscroll-contain pr-3" : "";
  return <ol className={`relative ml-2 grid gap-0 ${scrollClass}`}>{workOrders.map(order => (
    <li key={order.id} className="relative grid gap-2 pb-4 pl-6 before:absolute before:bottom-0 before:left-[5px] before:top-0 before:border-l before:border-fixops-border last:pb-0">
      <span aria-hidden="true" className="absolute left-0 top-1.5 h-2.5 w-2.5 rounded-full border-2 border-fixops-primary bg-white" />
      <div className="flex flex-wrap items-center justify-between gap-2"><h4 className="font-semibold">{order.title || `작업지시 #${order.id}`}</h4><span className="rounded-full bg-fixops-background px-3 py-1 text-xs font-semibold">{labels[order.status] || order.status || "상태 확인 중"}</span></div>
      <p className="text-xs text-fixops-muted">{formatDate(order.createdAt)} · 우선순위 {labels[order.priority] || order.priority || "—"}</p>
    </li>
  ))}</ol>;
}
