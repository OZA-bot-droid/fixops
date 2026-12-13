import test from "node:test";
import assert from "node:assert/strict";
import { completionReportValid, normalizeCompletionReport, COMPLETION_REPORT_MAX } from "../src/features/workorder/utils/completionReport.mjs";

test("trims both fields and preserves internal line breaks", () => {
  assert.deepEqual(normalizeCompletionReport("  배관 균열  ", "  배관 교체\n정상 작동 확인  "), {
    failureCause: "배관 균열", workContent: "배관 교체\n정상 작동 확인",
  });
});

test("requires both cause and work content", () => {
  for (const value of [null, undefined, 42, "", " \n\t "]) {
    assert.equal(completionReportValid(value, "작업"), false);
    assert.equal(completionReportValid("원인", value), false);
    assert.throws(() => normalizeCompletionReport(value, "작업"));
    assert.throws(() => normalizeCompletionReport("원인", value));
  }
});

test("limits both fields to 2000 characters before part returns", () => {
  const max = "가".repeat(COMPLETION_REPORT_MAX);
  assert.equal(completionReportValid(max, max), true);
  assert.equal(completionReportValid(max + "가", max), false);
  assert.equal(completionReportValid(max, max + "가"), false);
});
