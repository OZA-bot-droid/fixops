import { test } from "node:test";
import assert from "node:assert/strict";
import { streamScope, readPendingStream, savePendingStream, clearPendingStream } from "./pendingStream.mjs";

const auth = { status: "authenticated", user: { id: 1, accountType: "PERSONAL" } };
const scope = streamScope(auth, 2, 3, "ADMIN");
const pending = { conversationId: "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", requestKey: "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb" };

function storage() {
  const values = new Map();
  return {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
    values,
  };
}

test("only request identifiers and scope are persisted", () => {
  const s = storage();
  savePendingStream(scope, { ...pending, message: "secret", token: "token" }, s, 100);
  assert.deepEqual(readPendingStream(scope, s, 200), pending);
  assert.ok(![...s.values.values()][0].includes("secret"));
  assert.ok(![...s.values.values()][0].includes("token"));
});

test("different member, organization, complex or role cannot restore", () => {
  const s = storage();
  savePendingStream(scope, pending, s, 100);
  for (const other of [
    streamScope({ ...auth, user: { id: 9 } }, 2, 3, "ADMIN"),
    streamScope(auth, 5, 3, "ADMIN"),
    streamScope(auth, 2, 4, "ADMIN"),
    streamScope(auth, 2, 3, "TECHNICIAN"),
    streamScope(auth, 2, 3, "USER"),
  ]) assert.equal(readPendingStream(other, s, 200), null);
});

test("stale requests and malformed storage are ignored", () => {
  const s = storage();
  savePendingStream(scope, pending, s, 100);
  assert.equal(readPendingStream(scope, s, 600101), null);
  s.setItem("fixops_ai_pending_stream", "{");
  assert.equal(readPendingStream(scope, s, 200), null);
});

test("cleanup cannot erase a newer request", () => {
  const s = storage();
  savePendingStream(scope, pending, s, 100);
  clearPendingStream(scope, "different", s);
  assert.deepEqual(readPendingStream(scope, s, 200), pending);
  clearPendingStream(scope, pending.requestKey, s);
  assert.equal(readPendingStream(scope, s, 200), null);
});

test("storage denied does not block chat", () => {
  const s = { getItem(){throw Error();}, setItem(){throw Error();} };
  assert.doesNotThrow(() => savePendingStream(scope, pending, s));
  assert.equal(readPendingStream(scope, s), null);
  assert.doesNotThrow(() => clearPendingStream(scope, null, s));
});
