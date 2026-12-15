const DISPLAY_INTERVAL_MS = 25;
const DISPLAY_CHARS = 3;

// SSE로 수신한 문자만 출력한다. 완료/오류/취소 후에는 예약된 출력도 제거한다.
export function createStreamDisplayBuffer(emit, {
  schedule = setTimeout,
  cancel = clearTimeout,
} = {}) {
  let pending = "";
  let timer = null;
  let stopped = false;

  function tick() {
    timer = null;
    if (stopped || !pending) return;

    // 수신량이 많으면 출력 속도를 높여 화면이 지나치게 늦어지지 않게 한다.
    // Array.from은 surrogate pair를 분리하지 않는다.
    const chars = Array.from(pending);
    const count = Math.max(DISPLAY_CHARS, Math.ceil(chars.length / 12));
    const chunk = chars.slice(0, count).join("");
    pending = pending.slice(chunk.length);
    emit(chunk);
    if (!stopped && pending && timer === null) {
      timer = schedule(tick, DISPLAY_INTERVAL_MS);
    }
  }

  return {
    push(chunk) {
      if (stopped || typeof chunk !== "string" || !chunk) return;
      pending += chunk;
      if (timer === null) tick();
    },
    stop() {
      stopped = true;
      pending = "";
      if (timer !== null) cancel(timer);
      timer = null;
    },
  };
}
