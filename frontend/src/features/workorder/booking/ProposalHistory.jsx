import { EmptyState } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { useQuery } from "../hooks/useQuery";
import { formatDate, formatTime } from "../utils/dateTime";
import { QueryState } from "../components/QueryState";
import { State } from "../components/State";
import { memberName } from "../utils/displayNames";

export function ProposalHistory({ id, ctx }) {
  const q = useQuery(id, (s) => bookings.proposals(id, s));
  return (
    <QueryState query={q}>
      {(rows) =>
        rows.length ? (
          <ol className="ml-2 grid gap-4 border-l-2 border-fixops-border pl-5">
            {rows.map((p, index) => (
              <li key={p.id} className="relative grid gap-2">
                <span className="absolute -left-[26px] top-1 h-3 w-3 rounded-full border-2 border-white bg-fixops-primary" />
                <div className="flex flex-wrap items-center gap-2">
                  <strong className="text-sm">
                    {index + 1}차 제안 · {formatDate(p.createdAt)}
                  </strong>
                  <State value={p.status} />
                </div>
                <p className="text-sm">
                  {formatDate(p.startAt)} ~ {formatTime(p.endAt)}
                </p>
                <p className="break-words text-xs text-fixops-muted">
                  제안자: {p.proposedByName || memberName(ctx, p.proposedBy)}
                  {" · "}
                  {p.reason || "제안 사유 없음"}
                </p>
                {p.respondedAt && (
                  <p className="text-xs text-fixops-muted">
                    응답자:{" "}
                    {p.respondedByName || memberName(ctx, p.respondedBy)}
                    {" · "}
                    {formatDate(p.respondedAt)}
                    {" · "}
                    {p.responseReason || "응답 사유 없음"}
                  </p>
                )}
              </li>
            ))}
          </ol>
        ) : (
          <EmptyState />
        )
      }
    </QueryState>
  );
}
