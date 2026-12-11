import { Alert, Field } from "../../../components/ui";
import { bookings } from "../api/bookingApi";
import {
  formatDate,
  formatTime,
  todayKST,
  rangeDate,
  kstInstant,
} from "../utils/dateTime";
import { ActionModal } from "../components/ActionModal";
import { errorCode } from "../../../api/errors";
import { message } from "../utils/errors";

export function BookingActionModal({ action, id, b, onClose, onSuccess }) {
  function formatBookingError(e) {
    if (errorCode(e) === "BOOKING_CONFLICT") {
      if (action === "accept") {
        return (
          "다른 예약이 해당 시간대를 점유하고 있어 수락할 수 없습니다. " +
          "최신 예약 정보를 확인한 후 다른 시간을 제안해 주세요."
        );
      }

      if (action === "propose") {
        return (
          "제안한 시간이 다른 예약과 겹칩니다. " +
          "다른 방문 시간을 선택해 주세요."
        );
      }
    }

    return message(e);
  }

  return (
    <ActionModal
      key={action}
      idempotent
      formatError={formatBookingError}
      title={
        {
          reject: "제안 거절",
          propose: "방문 시간 제안",
          accept: "제안 수락",
          cancel: "예약 취소",
          complete: "방문 완료",
        }[action]
      }
      description={
        {
          reject: "현재 방문 시간 제안을 거절합니다. 사유를 입력해 주세요.",
          propose: "새로운 방문 시간을 제안합니다.",
          accept: "현재 제안된 방문 일정으로 예약을 확정합니다.",
          cancel: "방문 예약을 취소합니다. 취소 사유를 입력해 주세요.",
          complete:
            "실제로 수행한 방문을 완료 처리합니다. 작업지시 완료와는 별개입니다.",
        }[action]
      }
      onClose={onClose}
      onSuccess={onSuccess}
      build={(f) => {
        const reason = String(f.get("reason") ?? "").trim();
        if (action === "propose") {
          const date = f.get("date"),
            start = f.get("start"),
            end = f.get("end");
          if (!date || !start || !end || start >= end)
            throw new Error("시작 및 종료 시간을 확인하세요.");
          return {
            currentProposalId: b.currentProposalId,
            startAt: kstInstant(date, start),
            endAt: kstInstant(date, end),
            reason: reason || null,
          };
        }
        if (["reject", "cancel"].includes(action)) {
          if (!reason) throw new Error("사유를 입력하세요.");
          return { reason };
        }
        return null;
      }}
      execute={(body, key) =>
        action === "propose"
          ? bookings.propose(id, body, key)
          : action === "accept"
            ? bookings.accept(id, b.currentProposalId, key)
            : action === "reject"
              ? bookings.reject(id, b.currentProposalId, body, key)
              : action === "cancel"
                ? bookings.cancel(id, body, key)
                : bookings.complete(id, key)
      }
    >
      {action === "propose" ? (
        <>
          <Alert>
            협의 중인 예약은 최초 예약용 가용 시간 API를 사용하지 않습니다.
            제안한 시간의 유효성은 서버에서 최종 확인합니다.
          </Alert>
          <Field
            label="방문 날짜 (KST)"
            name="date"
            type="date"
            required
            defaultValue={new Intl.DateTimeFormat("en-CA", {
              timeZone: "Asia/Seoul",
              year: "numeric",
              month: "2-digit",
              day: "2-digit",
            }).format(new Date(b.startAt))}
            // 선택 가능한 최소 날짜(내일부터)
            // min={rangeDate(todayKST(), 1)}

            // 선택 가능한 최소 날짜(오늘부터)
            min={todayKST()}
            max={rangeDate(todayKST(), 30)}
          />
          <div className="grid grid-cols-2 gap-3">
            <Field
              label="시작"
              name="start"
              type="time"
              min="09:00"
              max="17:30"
              step="1800"
              required
              defaultValue={formatTime(b.startAt)}
            />

            <Field
              label="종료"
              name="end"
              type="time"
              min="09:30"
              max="18:00"
              step="1800"
              required
              defaultValue={formatTime(b.endAt)}
            />
          </div>
          <Field
            label="제안 사유 (선택)"
            name="reason"
            as="textarea"
            maxLength={1000}
          />
        </>
      ) : ["reject", "cancel"].includes(action) ? (
        <Field
          label="사유"
          name="reason"
          as="textarea"
          required
          maxLength={1000}
        />
      ) : (
        <p className="text-sm">
          {formatDate(b.startAt)} ~ {formatTime(b.endAt)} 일정을{" "}
          {action === "accept" ? "수락" : "방문 완료"} 처리하시겠습니까?
        </p>
      )}
    </ActionModal>
  );
}
