import axios from "axios";
import api, { unwrap } from "../../../api/client.js";
import { createSseParser } from "../util/sseParser.js";
import {
  getSnapshot,
  subscribe,
  getGeneration,
} from "../../../api/authSession.js";

const BASE = "/ai/conversations";

const SSE_TOTAL_TIMEOUT_MS = 180_000;
const SSE_IDLE_TIMEOUT_MS = 45_000;

function orgHeaders(organizationId) {
  return {
    "X-Organization-Id": organizationId,
  };
}

// SSE 요청의 HTTP 오류 응답을 JSON으로 변환한다.
async function streamAdapter(config) {
  const adapter = axios.getAdapter("fetch", config);

  try {
    return await adapter(config);

  } catch (error) {
    if (error.response?.data?.getReader) {
      try {
        error.response.data = await new Response(
          error.response.data
        ).json();
      } catch {
        error.response.data = {};
      }
    }

    throw error;
  }
}

// 대화방 생성
export async function createConversation({
  organizationId,
  complexId,
  title,
  requestKey,
  signal,
}) {
  const response = await api.post(
    BASE,
    {
      complex_id: complexId,
      title,
    },
    {
      headers: {
        ...orgHeaders(organizationId),
        "Idempotency-Key": requestKey,
      },
      signal,
    },
  );

  return unwrap(response);
}

// 대화방 목록 조회
export async function fetchConversations({ organizationId, complexId, signal }) {
  const response = await api.get(BASE, {
    headers: orgHeaders(organizationId),
    params: complexId == null ? {} : { complex_id: complexId },
    signal,
  });

  return unwrap(response);
}

// 대화방 상세 및 메시지 조회
export async function fetchConversationDetail({
  organizationId,
  conversationId,
  signal,
}) {
  const response = await api.get(`${BASE}/${conversationId}`, {
    headers: orgHeaders(organizationId),
    signal,
  });

  return unwrap(response);
}

async function requestConversationStream({
  endpoint,
  method = "post",
  organizationId,
  payload,
  requestKey,
  onDelta,
  onStatus,
  onPendingUser,
  signal,
}) {

  signal?.throwIfAborted();
  const generation = getGeneration();
  const controller = new AbortController();
  let completed = null;
  let streamError = null;
  let idleTimeout;

  const totalTimeout = setTimeout(() => {
    controller.abort(new Error("STREAM_TOTAL_TIMEOUT"));
  }, SSE_TOTAL_TIMEOUT_MS);

  const resetIdleTimeout = () => {
    clearTimeout(idleTimeout);

    idleTimeout = setTimeout(() => {
      controller.abort(new Error("STREAM_IDLE_TIMEOUT"));
    }, SSE_IDLE_TIMEOUT_MS);
  };

  const abortExternal = () => controller.abort(signal.reason);
  const checkAuth = () => {
    if (getGeneration() !== generation || getSnapshot().status !== "authenticated") {
      controller.abort(new Error("AUTH_STATE_CHANGED"));
    }
  };
  const unsubscribe = subscribe(checkAuth);
  signal?.addEventListener("abort", abortExternal, { once: true });
  if (signal?.aborted) abortExternal();
  checkAuth();
  resetIdleTimeout();

  try {
    const response = await api.request({
      url: endpoint,
      method,
      data: payload,
      adapter: streamAdapter,
      responseType: "stream",
      headers: {
        Accept: "text/event-stream",
        ...orgHeaders(organizationId),
        ...(method === "post" ? { "Idempotency-Key": requestKey } : {}),
      },
      signal: controller.signal,
      timeout: 0,
    });

    if (!response.data?.getReader) throw new Error("STREAM_BODY_MISSING");
    const reader = response.data.getReader();

    const parser = createSseParser(({ name, data: raw }) => {

      if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");
      if (!["status", "delta", "done", "error", "pending_user"].includes(name)) return;
      const data = JSON.parse(raw);

      if (name === "status") onStatus?.(data);
      else if (name === "delta") onDelta?.(data.text ?? "");
      else if (name === "pending_user") {
        if (method !== "get" || typeof data.content !== "string" || !data.content.trim()) {
          throw new Error("STREAM_INCOMPLETE");
        }
        onPendingUser?.(data.content);
      }

      else if (name === "done") {
        if (
          data.success !== true ||
          !data.data?.user_message ||
          !data.data?.assistant_message
        ) {
          throw new Error("STREAM_INCOMPLETE");
        }

        completed = data.data;
        return false;

      } else {
        streamError = new Error(data.code || "CHAT_STREAM_FAILED");
        streamError.code = data.code || "CHAT_STREAM_FAILED";
        streamError.retryable = data.retryable === true;
        return false;
      }
    });

    try {
      while (!completed && !streamError) {
        const { value, done } = await reader.read();
        if (done) break;
        if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");
        if (value?.byteLength) {
          resetIdleTimeout();
          parser.push(value);
        }
      }
    } finally {
      reader.releaseLock();
    }

    if (getGeneration() !== generation) {
      throw new Error("AUTH_STATE_CHANGED");
    }

    if (streamError) throw streamError;

    if (!completed) {
      throw new Error("STREAM_INCOMPLETE");
    }

    return completed;

  } catch (error) {
    if (controller.signal.aborted) {
      throw controller.signal.reason ?? error;
    }

    throw error;
  } finally {
    unsubscribe();
    signal?.removeEventListener("abort", abortExternal);
    clearTimeout(totalTimeout);
    clearTimeout(idleTimeout);
    controller.abort();
  }
}

export function startConversationStream({
  organizationId,
  complexId,
  message,
  requestKey,
  onDelta,
  onStatus,
  signal,
}) {
  return requestConversationStream({
    endpoint: `${BASE}/start/stream`,
    organizationId,
    payload: { complex_id: complexId, message, top_k: 3 },
    requestKey,
    onDelta,
    onStatus,
    signal,
  });
}

export function sendConversationMessageStream({
  organizationId,
  conversationId,
  message,
  requestKey,
  onDelta,
  onStatus,
  signal,
}) {
  return requestConversationStream({
    endpoint: `${BASE}/${conversationId}/messages/stream`,
    organizationId,
    payload: { message, top_k: 3 },
    requestKey,
    onDelta,
    onStatus,
    signal,
  });
}

// 재접속은 읽기 전용 GET이며 질문을 다시 전송하지 않는다.
export function resumeConversationMessageStream({
  organizationId, conversationId, requestKey, onDelta, onStatus, onPendingUser, signal,
}) {
  return requestConversationStream({
    method: "get",
    endpoint: `${BASE}/${conversationId}/messages/stream/${requestKey}`,
    organizationId, onDelta, onStatus, onPendingUser, signal,
  });
}

// 대화방 삭제
export async function deleteConversation({ organizationId, conversationId }) {
  await api.delete(`${BASE}/${conversationId}`, {
    headers: orgHeaders(organizationId),
  });
}

export async function renameConversation({
  organizationId,
  conversationId,
  title,
}) {
  const response = await api.patch(
    `${BASE}/${conversationId}`,
    { title },
    {
      headers: orgHeaders(organizationId),
    },
  );

  return unwrap(response);
}
