// Assistant text is only a selection hint, never a booking authorization.
// Only a fresh explicit create request and an availability source can prepare a card.
export function bookingCandidate(question, assistant) {
  if (typeof question !== "string" || !assistant || typeof assistant.content !== "string") return null;
  if (!/예약\s*(?:해\s*줘|해\s*주|해\s*주세요|해\s*달|하겠|할래|하고\s*싶|하자|생성|등록|잡아|부탁|신청)|예약\s*(?:하겠습니다|합니다)/u.test(question)
      || /취소|변경|연기|예약\s*(?:하지\s*마|안\s*할)|예약\s*가능\s*(?:여부|한\s*시간)/u.test(question)) return null;

  const sources = (Array.isArray(assistant.sources) ? assistant.sources : []).filter((s) => s?.kind === "mcp"
    && s.source_service === "workorder" && s.tool_name === "get_available_slots");
  const ids = [...new Set(sources.map((s) => /^workorder:([1-9]\d{0,18})$/.exec(s.resource_id)?.[1]))];
  if (ids.length !== 1 || !ids[0] || BigInt(ids[0]) > 9223372036854775807n) return null;

  const times = (value) => [...value.matchAll(/(?<!\d)([01]?\d|2[0-3]):([0-5]\d)(?!\d)/g)]
    .map((m) => m[1].padStart(2, "0") + ":" + m[2]);
  const requested = [...new Set(times(question))];
  if (requested.length < 1 || requested.length > 2) return null;
  if (requested.length === 2 && !/\d:\d{2}\s*[~～–—-]\s*\d{1,2}:\d{2}/u.test(question)) return null;

  const answer = assistant.content.replace(/\*/g, "");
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
