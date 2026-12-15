import { useToast } from "../../../components/ui/ToastProvider";
import { useState } from "react";
import { Alert, Button, Card, Field, EmptyState } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import { rangeDate, todayKST, formatTime, formatDate } from "../utils/dateTime";
import { useQuery } from "../hooks/useQuery";
import { QueryState } from "../components/QueryState";
import { ActionModal } from "../components/ActionModal";
import { Info } from "../components/Info";
import { memberName } from "../utils/displayNames";

export function RequestForm({ ctx, target, onOpen }) {
  const { notify } = useToast();

  // 방문 희망일(내일부터)
  // const [date, setDate] = useState(() => rangeDate(todayKST(), 1)),
  //   [selected, setSelected] = useState(null),
  //   [reason, setReason] = useState(""),
  //   [confirm, setConfirm] = useState(false);

  // 방문 희망일(오늘부터)
  const [date, setDate] = useState(() => todayKST()),
    [selected, setSelected] = useState(null),
    [reason, setReason] = useState(""),
    [confirm, setConfirm] = useState(false);

  // 작업지시에 등록된 예상 소요시간
  const duration = target.estimatedDurationMinutes;

  const validDuration =
    Number.isInteger(duration) &&
    duration >= 30 &&
    duration <= 480 &&
    duration % 30 === 0;

  const key = `${target.id}:${date}:${duration}`;

  const q = useQuery(key, (s) => {
    if (!validDuration) {
      throw new Error("작업지시의 예상 소요시간이 올바르지 않습니다.");
    }

    return bookings.available(
      {
        workOrderId: target.id,
        date,
        durationMinutes: duration,
      },
      s,
    );
  });

  const chosen = (q.data?.slots ?? []).find((s) => s.slotId === selected);
  function reload() {
    setSelected(null);
    q.reload();
  }

  function buildDisplaySlots(data) {
    const { date, durationMinutes, slotIntervalMinutes, slots = [] } = data;

    // 업무 시작 및 종료 시각
    const businessStart = Date.parse(`${date}T09:00:00+09:00`);

    const businessEnd = Date.parse(`${date}T18:00:00+09:00`);

    const durationMs = durationMinutes * 60000;
    const intervalMs = slotIntervalMinutes * 60000;

    if (
      !Number.isFinite(businessStart) ||
      !Number.isFinite(businessEnd) ||
      !Number.isFinite(durationMs) ||
      !Number.isFinite(intervalMs) ||
      durationMs <= 0 ||
      intervalMs <= 0
    ) {
      return [];
    }

    // 서버가 반환한 실제 예약 가능 시간
    const availableSlots = new Map(
      slots.map((slot) => [
        `${Date.parse(slot.startAt)}:${Date.parse(slot.endAt)}`,
        slot,
      ]),
    );

    const result = [];

    // 전체 업무 시간 후보 생성
    for (
      let start = businessStart;
      start + durationMs <= businessEnd;
      start += intervalMs
    ) {
      const end = start + durationMs;

      const key = `${start}:${end}`;
      const availableSlot = availableSlots.get(key);

      result.push({
        key,
        slotId: availableSlot?.slotId ?? null,
        startAt: new Date(start).toISOString(),
        endAt: new Date(end).toISOString(),
        available: Boolean(availableSlot),
      });
    }

    return result;
  }

  return (
    <Card className="grid gap-5 p-6">
      <div>
        <p className="text-xs text-fixops-muted">WO-{target.id}</p>
        <h2 className="text-xl font-bold">{target.title}</h2>
        <p className="mt-2 text-sm text-fixops-muted">
          담당 기술자{" "}
          {memberName(ctx, target.assignedTo, target.assignedToName)}
        </p>
      </div>
      <div className="grid gap-3 sm:grid-cols-2">
        {/* 선택 가능한 최소 날짜(내일) */}
        {/* <Field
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
        /> */}

        {/* 선택 가능한 최소 날짜(오늘) */}
        <Field
          label="방문 희망일 (KST)"
          type="date"
          min={todayKST()}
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
          label="예상 방문 소요시간"
          value={
            duration < 60
              ? `${duration}분`
              : duration % 60 === 0
                ? `${duration / 60}시간`
                : `${Math.floor(duration / 60)}시간 ${duration % 60}분`
          }
          disabled
        />
      </div>
      <div className="flex items-center justify-between">
        <h3 className="font-bold">예약 가능 시간 (KST)</h3>
        <Button variant="secondary" onClick={reload}>
          다시 조회
        </Button>
      </div>
      <QueryState query={q}>
        {(data) => {
          const displaySlots = buildDisplaySlots(data);

          return (
            <>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-4">
                {displaySlots.map((slot) => {
                  const isSelected = slot.available && selected === slot.slotId;

                  return (
                    <Button
                      key={slot.key}
                      variant={isSelected ? "primary" : "secondary"}
                      disabled={!slot.available}
                      aria-pressed={isSelected}
                      onClick={() => setSelected(slot.slotId)}
                    >
                      {formatTime(slot.startAt)}
                      {" ~ "}
                      {formatTime(slot.endAt)}
                    </Button>
                  );
                })}
              </div>

              {data.slots.length === 0 && (
                <EmptyState
                  title={
                    data.unavailableReason || "예약 가능한 시간이 없습니다."
                  }
                />
              )}

              <p className="text-xs text-fixops-muted">
                {data.slots.length}개 후보 · 조회 시각{" "}
                {formatDate(data.checkedAt)}
              </p>
            </>
          );
        }}
      </QueryState>
      <Field
        label="요청 사항 (선택)"
        as="textarea"
        maxLength={1000}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
      />
      <Alert>
        선택한 방문 시간으로 예약이 즉시 확정됩니다. 다른 예약이 먼저 등록된
        경우, 시간을 다시 선택해야 합니다.
      </Alert>
      <div className="flex justify-end">
        <Button
          disabled={!validDuration || !chosen || q.loading || !!q.error}
          onClick={() => setConfirm(true)}
        >
          방문 예약
        </Button>
      </div>
      {confirm && chosen && (
        <ActionModal
          title="방문 예약 요청"
          // 방문 예약 당일 불가 설명문
          // description="선택한 방문 시간으로 예약이 즉시 확정됩니다. 당일 예약은 불가능하며 방문 시간은 09:00~18:00입니다."

          // 방문 예약 당일 가능 설명문
          description={
            "선택한 방문 시간으로 예약이 즉시 확정됩니다. " +
            "당일 예약도 가능하며 방문 시간은 09:00~18:00입니다. " +
            "최소 준비시간은 기존 예약 정책을 따릅니다."
          }
          idempotent
          onClose={({ refresh = false } = {}) => {
            setConfirm(false);

            if (refresh) {
              reload();
            }
          }}
          onSuccess={(r) => {
            setConfirm(false);
            notify("방문 예약을 확정했습니다.", { tone: "success" });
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
        </ActionModal>
      )}
    </Card>
  );
}
