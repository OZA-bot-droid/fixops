import { test } from "node:test";
import assert from "node:assert/strict";
import { formatMessageTime } from "./messageTime.mjs";

test("saved UTC message time is displayed in KST across midnight", () => {
  const result = formatMessageTime("2026-12-13T15:05:00Z");
  assert.match(result, /2026.*12.*14/);
  assert.match(result, /00:05/);
  assert.equal(result, formatMessageTime("2026-12-14T00:05:00+09:00"));
});

test("missing, invalid and timezone-less timestamps are not replaced with now", () => {
  for (const value of [undefined, null, "", "invalid", "2026-12-13T15:05:00"]) {
    assert.equal(formatMessageTime(value), null);
  }
});
