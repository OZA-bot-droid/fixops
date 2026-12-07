import { labels } from "../workorder/utils/constants";
import { formatDate } from "../workorder/utils/dateTime";

export default function AssetHistoryTimeline({ workOrders }) {
  if (!workOrders.length) return <p className="py-6 text-sm text-fixops-muted">연결된 작업 이력이 없습니다.</p>;
  return <ol className="relative ml-2 grid gap-0 border-l border-fixops-border">{workOrders.map(order => (
    <li key={order.id} className="relative grid gap-2 pb-6 pl-6 last:pb-0">
      <span aria-hidden="true" className="absolute -left-[5px] top-1.5 h-2.5 w-2.5 rounded-full border-2 border-fixops-primary bg-white" />
      <div className="flex flex-wrap items-center justify-between gap-2"><h4 className="font-semibold">{order.title || `작업지시 #${order.id}`}</h4><span className="rounded-full bg-fixops-background px-3 py-1 text-xs font-semibold">{labels[order.status] || order.status || "상태 확인 중"}</span></div>
      <p className="text-xs text-fixops-muted">{formatDate(order.createdAt)} · 작업지시 #{order.id} · 우선순위 {labels[order.priority] || order.priority || "—"}</p>
      {order.description && <p className="whitespace-pre-wrap text-sm text-fixops-muted">{order.description}</p>}
    </li>
  ))}</ol>;
}
