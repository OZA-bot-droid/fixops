import test from "node:test";
import assert from "node:assert/strict";
import { togglePermissionBundle } from "./adminPermissionEditor.mjs";
test("bundle toggles on and off without removing unrelated grants",()=>{
  const on=togglePermissionBundle(["OTHER"],["A","B"]);
  assert.deepEqual(on,["OTHER","A","B"]);
  assert.deepEqual(togglePermissionBundle(on,["A","B"]),["OTHER"]);
});
test("partial selection completes bundle and deduplicates",()=>{
  assert.deepEqual(togglePermissionBundle(["A"],["A","B","B"]),["A","B"]);
  assert.deepEqual(togglePermissionBundle(["A"],[]),["A"]);
});
