import { test } from "node:test";
import assert from "node:assert/strict";
import { createStreamDisplayBuffer } from "./streamDisplayBuffer.mjs";

function fixture() {
  const output = [];
  const timers = new Map();
  let nextId = 0;
  const buffer = createStreamDisplayBuffer((chunk) => output.push(chunk), {
    schedule(fn, delay) {
      assert.equal(delay, 25);
      const id = ++nextId;
      timers.set(id, fn);
      return id;
    },
    cancel(id) { timers.delete(id); },
  });
  function advance() {
    const [id, fn] = timers.entries().next().value;
    timers.delete(id);
    fn();
  }
  function drain() {
    while (timers.size) advance();
  }
  return { buffer, output, timers, advance, drain };
}

test("first characters appear immediately and queued SSE chunks preserve order", () => {
  const { buffer, output, timers, drain } = fixture();
  buffer.push("가나다라마바사");
  assert.deepEqual(output, ["가나다"]);
  buffer.push(" ABC");
  assert.equal(timers.size, 1);
  drain();
  assert.equal(output.join(""), "가나다라마바사 ABC");
  assert.equal(timers.size, 0);
  buffer.push("다음");
  assert.equal(output.at(-1), "다음");
});

test("large bursts catch up and preserve Unicode and whitespace", () => {
  const { buffer, output, drain } = fixture();
  const input = "한글🙂\n  ".repeat(80);
  buffer.push(input);
  assert.ok(Array.from(output[0]).length > 3);
  drain();
  assert.equal(output.join(""), input);
  assert.ok(output.every(chunk => !/[\uD800-\uDBFF]$/.test(chunk)));
});

test("completion, failure or abort drops pending output and rejects late chunks", () => {
  const { buffer, output, timers, drain } = fixture();
  buffer.push("123456789");
  const late = timers.values().next().value;
  buffer.stop();
  buffer.stop();
  assert.equal(timers.size, 0);
  late();
  buffer.push("late");
  drain();
  assert.deepEqual(output, ["123"]);
});

test("buffers remain isolated between requests", () => {
  const first = fixture();
  const second = fixture();
  first.buffer.push("첫 번째 요청");
  second.buffer.push("두 번째 요청");
  first.buffer.stop();
  second.drain();
  assert.equal(first.output.join(""), "첫 번");
  assert.equal(second.output.join(""), "두 번째 요청");
});
