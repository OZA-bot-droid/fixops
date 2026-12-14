import { test } from "node:test";
import assert from "node:assert/strict";
import { bookingCandidate, matchesBookingProposal } from "../src/features/ai/util/bookingCard.mjs";

const source = { kind: "mcp", source_service: "workorder", tool_name: "get_available_slots", resource_id: "workorder:2" };
const assistant = { content: "작업지시 2번의 **2026년 12월 15일 10:00–11:00(KST)** 시간은 방문 가능 후보입니다.", sources: [source] };
const question = "10:00–11:00 으로 예약해 줘";
const candidate = {workOrderId: "2", date: "2026-12-15", startAt: "2026-12-15T01:00:00.000Z", endAt: "2026-12-15T02:00:00.000Z"};
test("explicit selected slot produces KST candidate", () => {
  assert.deepEqual(bookingCandidate(question, assistant), candidate);
  assert.deepEqual(bookingCandidate("10:00에 예약해 줘", assistant), candidate);
});
test("lookup, no time or cancellation do not prepare", () => {
  for (const q of ["10:00 방문 가능 시간 보여줘", "조회된 방문 가능 시간으로 예약해 줘", "10:00 예약 취소", "10:00 또는 11:00 예약해 줘", "10:00 예약하지 마"]) assert.equal(bookingCandidate(q, assistant), null);
});
test("no trusted availability source or ambiguous target is rejected", () => {
  assert.equal(bookingCandidate(question, {...assistant, sources: []}), null);
  assert.equal(bookingCandidate(question, {...assistant, sources: [source, {...source, resource_id: "workorder:3"}]}), null);
  assert.equal(bookingCandidate("작업지시 3번 10:00 예약해 줘", assistant), null);
});
test("date and selected time must match", () => {
  assert.equal(bookingCandidate("2026-12-16 10:00 예약해 줘", assistant), null);
  assert.equal(bookingCandidate("10:00~12:00 예약해 줘", assistant), null);
  assert.equal(bookingCandidate(question, {...assistant, content: assistant.content.replace("12월 15일", "2월 30일")}), null);
});
test("only exact live proposal is accepted", () => {
  const proposal = {...candidate, operation: "create_schedule", proposalId: "abc", expiresAt: "2026-12-15T00:30:00Z"};
  const now = Date.parse("2026-12-15T00:00:00Z");
  assert.equal(matchesBookingProposal(candidate, proposal, now), true);
  for (const changed of [{endAt: "2026-12-15T03:00:00Z"}, {workOrderId: "3"}, {expiresAt: "2026-12-14T23:00:00Z"}, {operation: "cancel_schedule"}]) {
    assert.equal(matchesBookingProposal(candidate, {...proposal, ...changed}, now), false);
  }
});
