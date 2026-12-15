// Assistant text is only a selection hint, never a booking authorization.
// Only a fresh explicit create request and an availability source can prepare a card.

// 한국어 시간 표현을 HH:mm 형식으로 변환
function normalizeKoreanTime(value) {
  return value.replace(
    /(?<![가-힣\d])(오전|오후)\s*(1[0-2]|[1-9])\s*시(?:\s*([0-5]?\d)\s*분)?(?!\s*[\d:반])/gu,
    (_, period, hour, minute) => {
      const hours =
        Number(hour) % 12 + (period === "오후" ? 12 : 0);

      const minutes = Number(minute ?? 0);

      return (
        String(hours).padStart(2, "0") +
        ":" +
        String(minutes).padStart(2, "0")
      );
    }
  );
}

export function bookingCandidate(question, assistant) {
  if (typeof question !== "string" || !assistant || typeof assistant.content !== "string") return null;
  if (!/예약\s*(?:해\s*줘|해\s*주|해\s*주세요|해\s*달|하겠|할래|하고\s*싶|하자|생성|등록|잡아|부탁|신청)|예약\s*(?:하겠습니다|합니다)/u.test(question)
      || /취소|변경|연기|예약\s*(?:하지\s*마|안\s*할)|예약\s*가능\s*(?:여부|한\s*시간)/u.test(question)) return null;

  const sources = (Array.isArray(assistant.sources) ? assistant.sources : []).filter((s) => s?.kind === "mcp"
    && s.source_service === "workorder" && s.tool_name === "get_available_slots");
  const ids = [...new Set(sources.map((s) => /^workorder:([1-9]\d{0,18})$/.exec(s.resource_id)?.[1]))];
  if (ids.length !== 1 || !ids[0] || BigInt(ids[0]) > 9223372036854775807n) return null;

  const normalizedQuestion = normalizeKoreanTime(question);

  // 변환되지 않은 오전·오후 표현은 모호한 시간으로 처리
  if (/오전|오후/u.test(normalizedQuestion)) return null;

  const times = (value) => [...value.matchAll(/(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)/g)]
    .map((m) => m[1].padStart(2, "0") + ":" + m[2]);

  const requested = [...new Set(times(normalizedQuestion))];

  if (requested.length < 1 || requested.length > 2) return null;

  if (requested.length === 2 && !/\d:\d{2}\s*[~～–—-]\s*\d{1,2}:\d{2}/u.test(normalizedQuestion)) return null;

  const answer = assistant.content
    .replace(/\*/g, "")
    .replace(/\\([~～–—-])/gu, "$1");
  const datePattern = /(?<!\d)(\d{4})(?:년\s*|-)(\d{1,2})(?:월\s*|-)(\d{1,2})(?:일)?(?!\d)/gu;
  const dates = [...new Set([...answer.matchAll(datePattern)].map((m) =>
    m[1] + "-" + m[2].padStart(2, "0") + "-" + m[3].padStart(2, "0")))];
  if (dates.length !== 1) return null;
  const date = dates[0];
  const midday = new Date(date + "T12:00:00Z");
  if (!Number.isFinite(+midday) || midday.toISOString().slice(0, 10) !== date) return null;
  const explicitDates = [...question.matchAll(datePattern)].map((m) =>
    m[1] + "-" + m[2].padStart(2, "0") + "-" + m[3].padStart(2, "0"));
  if (explicitDates.some((d) => d !== date)) return null;
  const explicitIds = [...question.matchAll(/작업\s*지시\s*#?\s*([1-9]\d*)\s*번?/gu)].map((m) => m[1]);
  const answerIds = [...answer.matchAll(/작업\s*지시\s*#?\s*([1-9]\d*)\s*번?/gu)].map((m) => m[1]);
  if (explicitIds.some((id) => id !== ids[0]) || answerIds.some((id) => id !== ids[0])) return null;
  const monthDays = [...question.matchAll(/(?<!\d)(\d{1,2})월\s*(\d{1,2})일/gu)]
    .map((m) => m[1].padStart(2, "0") + "-" + m[2].padStart(2, "0"));
  if (monthDays.some((d) => d !== date.slice(5))) return null;

  const ranges = [...answer.matchAll(/(?<!\d)([01]?\d|2[0-3]):([0-5]\d)\s*[~～–—-]\s*([01]?\d|2[0-3]):([0-5]\d)(?!\d)/gu)]
    .map((m) => [m[1].padStart(2, "0") + ":" + m[2], m[3].padStart(2, "0") + ":" + m[4]]);
  const matching = [...new Set(ranges.filter(([start, end]) => start === requested[0]
    && (!requested[1] || end === requested[1]) && start < end).map((r) => r.join("/")))];
  if (matching.length !== 1) return null;
  const [start, end] = matching[0].split("/");
  return {
    workOrderId: ids[0], date,
    startAt: new Date(date + "T" + start + ":00+09:00").toISOString(),
    endAt: new Date(date + "T" + end + ":00+09:00").toISOString(),
  };
}

export function matchesBookingProposal(candidate, proposal, now = Date.now()) {
  return Boolean(proposal && typeof proposal.proposalId === "string" && proposal.proposalId
    && proposal.operation === "create_schedule"
    && String(proposal.workOrderId) === candidate.workOrderId && proposal.date === candidate.date
    && Date.parse(proposal.startAt) === Date.parse(candidate.startAt)
    && Date.parse(proposal.endAt) === Date.parse(candidate.endAt)
    && Date.parse(proposal.expiresAt) > now);
}

// Cancellation uses only the user's explicit schedule ID, never a WorkOrder ID
// or an identifier inferred from the assistant's free-form text.
export function cancellationCandidate(question) {
  if (typeof question !== "string") return null;
  const parts = question.trim().split(/\s*(?:취소\s*)?사유\s*:\s*/u);
  if (parts.length > 2) return null;
  const command = parts[0].trim();
  const match = /^(?:(?:방문\s*)?예약\s*(?:번호\s*)?#?([1-9]\d{0,18})\s*번?\s*(?:을|를)?|#?([1-9]\d{0,18})\s*번\s*(?:방문\s*)?예약\s*(?:을|를)?)\s*취소\s*(?:해\s*(?:줘|주(?:세요|십시오))|하겠습니다|해주세요|요청|할래요?)?\s*[.!]?$/u.exec(command);
  const scheduleId = match?.[1] ?? match?.[2];
  if (!scheduleId || BigInt(scheduleId) > 9223372036854775807n) return null;
  const reason = cancellationReason(parts[1] ?? "");
  if (parts.length === 2 && !reason && parts[1].trim()) return null;
  return { operation: "cancel_schedule", scheduleId, reason };
}

export function cancellationReason(value) {
  if (typeof value !== "string" || value.length > 1000) return "";
  return value.trim();
}

export function cancellationPrepareBody(candidate, complexId) {
  return {
    complex_id: complexId,
    operation: "cancel_schedule",
    schedule_id: candidate.scheduleId,
    reason: candidate.reason,
  };
}

export function matchesCancellationProposal(candidate, proposal, now = Date.now()) {
  return Boolean(candidate?.reason && proposal && typeof proposal.proposalId === "string" && proposal.proposalId
    && proposal.operation === "cancel_schedule"
    && proposal.scheduleId === candidate.scheduleId
    && typeof proposal.workOrderId === "string" && /^[1-9]\d{0,18}$/.test(proposal.workOrderId)
    && BigInt(proposal.workOrderId) <= 9223372036854775807n
    && proposal.reason === candidate.reason
    && proposal.canCancel === true
    && ["PENDING", "COUNTER_PROPOSED", "CONFIRMED"].includes(proposal.status)
    && Number.isFinite(Date.parse(proposal.startAt))
    && Date.parse(proposal.endAt) > Date.parse(proposal.startAt)
    && Date.parse(proposal.expiresAt) > now);
}

export function matchesCancellationReceipt(proposal, receipt) {
  return Boolean(receipt && receipt.scheduleId === proposal.scheduleId
    && receipt.workOrderId === proposal.workOrderId
    && receipt.status === "CANCELLED" && receipt.canCancel === false);
}
