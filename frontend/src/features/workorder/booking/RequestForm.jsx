import { useState } from "react";
import { Alert, Button, Card, Field, EmptyState } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { rangeDate, todayKST, formatTime, formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { ActionModal } from "../components/ActionModal";
import { Info } from "../components/Info";

export function RequestForm({ target, onOpen }) {
  const [date, setDate] = useState(() => rangeDate(todayKST(), 1)),
    [duration, setDuration] = useState("60"),
    [selected, setSelected] = useState(null),
    [reason, setReason] = useState(""),
    [confirm, setConfirm] = useState(false);
  const key = `${target.id}:${date}:${duration}`;
  const q = useQuery(key, (s) =>
    bookings.available(
      { workOrderId: target.id, date, durationMinutes: Number(duration) },
      s,
    ),
  );
  const chosen = (q.data?.slots ?? []).find((s) => s.slotId === selected);
  function reload() {
    setSelected(null);
    q.reload();
  }
  return (
    <Card className="grid gap-5 p-6">
      <div>
        <p className="text-xs text-fixops-muted">WO-{target.id}</p>
        <h2 className="text-xl font-bold">{target.title}</h2>
        <p className="mt-2 text-sm text-fixops-muted">
          담당 기술자 #{target.assignedTo}
        </p>
      </div>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field
          label="방문 희망일 (KST)"
          type="date"
          min={rangeDate(todayKST(), 1)}
          max={rangeDate(todayKST(), 30)}
          required
          value={date}
          onChange={(e) => {
            if (e.target.value) {
              setDate(e.target.value);
              setSelected(null);
            }
          }}
        />
        <Field
          label="방문 소요 시간"
          as="select"
          value={duration}
          onChange={(e) => {
            setDuration(e.target.value);
            setSelected(null);
          }}
        >
          {Array.from({ length: 16 }, (_, i) => (i + 1) * 30).map((n) => (
            <option key={n} value={n}>
              {n}분
            </option>
          ))}
        </Field>
      </div>
      <div className="flex items-center justify-between">
        <h3 className="font-bold">예약 가능 시간 (KST)</h3>
        <Button variant="secondary" onClick={reload}>
          다시 조회
        </Button>
      </div>
      <QueryState query={q}>
        {(data) => (
          <>
            {data.slots.length ? (
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-4">
                {data.slots.map((slot) => (
                  <Button
                    key={slot.slotId}
                    variant={selected === slot.slotId ? "primary" : "secondary"}
                    aria-pressed={selected === slot.slotId}
                    onClick={() => setSelected(slot.slotId)}
                  >
                    {formatTime(slot.startAt)} ~ {formatTime(slot.endAt)}
                  </Button>
                ))}
              </div>
            ) : (
              <EmptyState
                title={data.unavailableReason || "예약 가능한 시간이 없습니다."}
              />
            )}
            <p className="text-xs text-fixops-muted">
              {data.slots.length}개 후보 · 조회 시각{" "}
              {formatDate(data.checkedAt)}
            </p>
          </>
        )}
      </QueryState>
      <Field
        label="요청 사항 (선택)"
        as="textarea"
        maxLength={1000}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
      />
      <Alert>
        선택한 방문 시간은 기술자가 수락하기 전까지 확정되지 않습니다. 다른
        예약이 먼저 확정될 경우 방문 시간 변경이 필요할 수 있습니다.
      </Alert>
      <div className="flex justify-end">
        <Button
          disabled={!chosen || q.loading || !!q.error}
          onClick={() => setConfirm(true)}
        >
          예약 요청 확인
        </Button>
      </div>
      {confirm && chosen && (
        <ActionModal
          title="방문 예약 요청"
          description="선택한 방문 시간으로 예약을 요청합니다. 당일 예약은 불가능하며 방문 시간은 09:00~18:00입니다."
          idempotent
          onClose={() => {
            setConfirm(false);
            reload();
          }}
          onSuccess={(r) => {
            setConfirm(false);
            onOpen(r.id);
          }}
          build={() => ({
            workOrderId: target.id,
            startAt: chosen.startAt,
            endAt: chosen.endAt,
            reason: reason.trim() || null,
          })}
          execute={bookings.create}
        >
          <Info
            items={[
              ["작업지시", target.title],
              ["방문 시작", formatDate(chosen.startAt)],
              ["방문 종료", formatDate(chosen.endAt)],
              ["요청 사항", reason || "없음"],
            ]}
          />
          <p className="text-sm">
            예약 요청 후 기술자가 수락해야 방문 일정이 확정됩니다. 다른 예약이
            먼저 확정될 경우 방문 시간이 변경될 수 있습니다.
          </p>
        </ActionModal>
      )}
    </Card>
  );
}
