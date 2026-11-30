import { useState } from "react";
import { Alert, Button, Card } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { ACTIVE } from "../utils/constants";
import { listScope, assertListScope } from "../utils/queryScope";
import { todayKST, monthDate, kstInstant, formatTime } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";

// 월간 목록은 실제 예약 조회 API로 필요한 모든 페이지를 조회한다. 공휴일 목록 API가 없으므로 별도 달력 공휴일 판정은 하지 않는다.
export function Calendar({ ctx, onOpen }) {
  const [month, setMonth] = useState(todayKST().slice(0, 7));
  const next = monthDate(month, 1);
  const days = new Date(
    Date.UTC(Number(next.slice(0, 4)), Number(next.slice(5)) - 1, 0),
  ).getUTCDate();
  const offset = new Date(`${month}-01T12:00:00Z`).getUTCDay();
  const q = useQuery(
    JSON.stringify([listScope(ctx), ctx.role, month]),
    async (signal) => {
      let rows = [],
        page = 0;
      do {
        const params = {
          ...listScope(ctx),
          fromAt: kstInstant(`${month}-01`, "00:00"),
          toAt: kstInstant(`${next}-01`, "00:00"),
          page,
          size: 100,
          sort: "startAt,asc",
        };
        const data = assertListScope(
          await bookings.list(ctx.role, params, signal),
          params,
        );
        rows.push(...(data.content ?? []));
        page++;
        if (
          page >= data.totalPages ||
          data.last ||
          !(data.content ?? []).length
        )
          break;
        if (page >= 50)
          throw new Error(
            "한 달에 조회할 수 있는 일정 수를 초과했습니다. 예약 목록을 이용하세요.",
          );
      } while (true);
      return rows;
    },
  );
  return (
    <Card className="grid gap-4 p-5 sm:p-6">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-xl font-bold">{month.replace("-", "년 ")}월</h2>
        <div className="flex gap-2">
          <Button
            variant="secondary"
            onClick={() => setMonth((m) => monthDate(m, -1))}
          >
            이전 월
          </Button>
          <Button
            variant="secondary"
            onClick={() => setMonth(todayKST().slice(0, 7))}
          >
            이번 달
          </Button>
          <Button
            variant="secondary"
            onClick={() => setMonth((m) => monthDate(m, 1))}
          >
            다음 월
          </Button>
          <Button variant="secondary" onClick={q.reload}>
            새로고침
          </Button>
        </div>
      </div>
      <Alert>
        확정 방문 일정과 협의 중인 예약을 표시합니다. 실제 예약 가능 여부와
        공휴일은 예약 요청 화면에서 서버가 판정합니다.
      </Alert>
      <QueryState query={q}>
        {(rows) => (
          <div className="overflow-x-auto">
            <div className="grid min-w-[680px] grid-cols-7 gap-1">
              {["일", "월", "화", "수", "목", "금", "토"].map((day) => (
                <div
                  key={day}
                  className="py-2 text-center text-xs font-semibold text-fixops-muted"
                >
                  {day}
                </div>
              ))}
              {Array.from({ length: offset }, (_, i) => (
                <div key={`blank${i}`} />
              ))}
              {Array.from({ length: days }, (_, i) => {
                const day = `${month}-${String(i + 1).padStart(2, "0")}`;
                const list = rows.filter(
                  (r) =>
                    ACTIVE.includes(r.status) &&
                    new Intl.DateTimeFormat("en-CA", {
                      timeZone: "Asia/Seoul",
                      year: "numeric",
                      month: "2-digit",
                      day: "2-digit",
                    }).format(new Date(r.startAt)) === day,
                );
                return (
                  <div
                    key={day}
                    className="min-h-24 rounded-lg border border-fixops-border p-2"
                  >
                    <span className="text-xs font-semibold">{i + 1}</span>
                    {list.map((r) => (
                      <button
                        key={r.id}
                        type="button"
                        onClick={() => onOpen(r.id)}
                        className={`mt-1 block w-full truncate rounded px-1.5 py-1 text-left text-[11px] ${r.status === "CONFIRMED" ? "bg-blue-50 text-blue-700" : "bg-amber-50 text-amber-800"}`}
                        title={r.workOrderTitle}
                      >
                        {formatTime(r.startAt)}{" "}
                        {r.workOrderTitle || `#${r.workOrderId}`}
                      </button>
                    ))}
                  </div>
                );
              })}
            </div>
          </div>
        )}
      </QueryState>
    </Card>
  );
}
