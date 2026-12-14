import { test } from "node:test";
import assert from "node:assert/strict";
import { bookingCandidate, matchesBookingProposal, cancellationCandidate, cancellationReason, cancellationPrepareBody, matchesCancellationProposal, matchesCancellationReceipt } from "../src/features/ai/util/bookingCard.mjs";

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

const cancellation = { operation: "cancel_schedule", scheduleId: "7", reason: "방문 일정 변경" };
test("cancellation request uses explicit schedule ID and supports reason entry", () => {
  assert.deepEqual(cancellationCandidate("예약 7번 취소해 줘. 취소 사유: 방문 일정 변경"), cancellation);
  assert.deepEqual(cancellationCandidate("방문 예약 번호 7번을 취소해 주세요"), {...cancellation, reason: ""});
  assert.deepEqual(cancellationCandidate("7번 예약 취소해 줘"), {...cancellation, reason: ""});
  assert.deepEqual(cancellationCandidate("예약 9223372036854775807번 취소"), {...cancellation, scheduleId: "9223372036854775807", reason: ""});
});
test("cancellation avoids ambiguous, negative, lookup and WorkOrder ID requests", () => {
  for (const q of [
    "작업지시 7번 예약 취소해 줘", "예약 7번과 8번 취소해 줘",
    "예약 7번 취소하지 마", "예약 7번 취소 가능 여부 알려줘",
    "예약 7번 취소하는 방법", "예약 취소해 줘", "예약 0번 취소해 줘",
    "예약 9223372036854775808번 취소", "예약 7번 취소해 줘. 사유: " + "가".repeat(1001),
  ]) assert.equal(cancellationCandidate(q), null, q);
});
test("cancellation reason and prepare body do not contain write command credentials", () => {
  assert.equal(cancellationReason("  "), "");
  assert.equal(cancellationReason("가".repeat(1001)), "");
  assert.equal(cancellationReason("  일정 변경  "), "일정 변경");
  assert.deepEqual(cancellationPrepareBody(cancellation, null), {
    complex_id: null, operation: "cancel_schedule", schedule_id: "7", reason: "방문 일정 변경",
  });
  assert.equal(cancellationPrepareBody(cancellation, 1).complex_id, 1);
});
const cancellationProposal = {
  ...cancellation, proposalId: "proposal", workOrderId: "2",
  startAt: "2026-12-15T01:00:00Z", endAt: "2026-12-15T02:00:00Z",
  expiresAt: "2026-12-15T00:30:00Z", canCancel: true, status: "CONFIRMED",
};
test("only the exact authorized live cancellation proposal can be displayed", () => {
  const now = Date.parse("2026-12-15T00:00:00Z");
  assert.equal(matchesCancellationProposal(cancellation, cancellationProposal, now), true);
  for (const changed of [
    {scheduleId: "8"}, {operation: "create_schedule"}, {reason: "다른 사유"},
    {canCancel: false}, {status: "CANCELLED"}, {status: "UNKNOWN"}, {workOrderId: 2},
    {startAt: "bad"}, {endAt: "2026-12-15T00:00:00Z"}, {expiresAt: "2026-12-14T00:00:00Z"},
  ]) assert.equal(matchesCancellationProposal(cancellation, {...cancellationProposal, ...changed}, now), false);
});
test("cancellation success requires the matching cancelled receipt", () => {
  const receipt = {scheduleId: "7", workOrderId: "2", status: "CANCELLED", canCancel: false};
  assert.equal(matchesCancellationReceipt(cancellationProposal, receipt), true);
  for (const changed of [{scheduleId: "8"}, {workOrderId: "4"}, {status: "CONFIRMED"}, {canCancel: true}]) {
    assert.equal(matchesCancellationReceipt(cancellationProposal, {...receipt, ...changed}), false);
  }
  assert.equal(matchesCancellationReceipt(cancellationProposal, null), false);
});
