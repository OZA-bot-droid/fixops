import { labels } from "../utils/constants";

export function State({ value }) {
  const color = ["COMPLETED", "CONFIRMED", "ACCEPTED"].includes(value)
    ? "bg-emerald-50 text-emerald-700"
    : ["PENDING", "COUNTER_PROPOSED", "REPORTED", "HIGH"].includes(value)
      ? "bg-amber-50 text-amber-700"
      : ["ASSIGNED", "IN_PROGRESS"].includes(value)
        ? "bg-blue-50 text-blue-700"
        : ["REJECTED", "CANCELLED", "EXPIRED", "URGENT"].includes(value)
          ? "bg-red-50 text-red-700"
          : "bg-slate-100 text-slate-600";
  return (
    <span
      className={`inline-flex whitespace-nowrap rounded-full px-3 py-1 text-xs font-semibold ${color}`}
    >
      {labels[value] || value || "—"}
    </span>
  );
}
