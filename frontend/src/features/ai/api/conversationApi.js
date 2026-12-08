import { createSseParser } from "../util/sseParser.js";
import api from "../../../api/client.js";
import {
  getAccessToken,
  getSnapshot,
  subscribe,
  getGeneration,
  isAccessTokenExpiring,
  refreshAuth,
} from "../../../api/authSession.js";

const BASE = "/ai/conversations";

const SSE_TOTAL_TIMEOUT_MS = 180_000;
const SSE_IDLE_TIMEOUT_MS = 45_000;

function orgHeaders(organizationId) {
  return {
    "X-Organization-Id": organizationId,
  };
}

// 대화방 목록 조회
export async function fetchConversations({ organizationId, complexId }) {
  const response = await api.get(BASE, {
    headers: orgHeaders(organizationId),
    params: complexId == null ? {} : { complex_id: complexId },
  });

  return response.data;
}

// 새로운 대화방 생성
export async function createConversation({ organizationId, complexId }) {
  const response = await api.post(
    BASE,
    {
      title: "새 대화",
      complex_id: complexId,
    },
    {
      headers: orgHeaders(organizationId),
    },
  );

  return response.data;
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

  return response.data;
}

export async function startConversation({
  organizationId,
  complexId,
  message,
  requestKey,
}) {
  const response = await api.post(
    `${BASE}/start`,
    {
      complex_id: complexId,
      message,
      top_k: 3,
    },
    {
      headers: {
        ...orgHeaders(organizationId),
        "Idempotency-Key": requestKey,
      },
      timeout: 180000,
    },
  );

  return response.data;
}

// 메시지 전송 (멱등성 요청 키 포함)
export async function sendConversationMessage({
  organizationId,
  conversationId,
  message,
  requestKey,
}) {
  const response = await api.post(
    `${BASE}/${conversationId}/messages`,
    {
      message,
      top_k: 3,
    },
    {
      headers: {
        ...orgHeaders(organizationId),
        "Idempotency-Key": requestKey,
      },
      timeout: 180000,
    },
  );

  return response.data;
}

async function postConversationStream({
  endpoint,
  organizationId,
  payload,
  requestKey,
  onDelta,
  onStatus,
  signal,
}) {
  signal?.throwIfAborted();
  const generation = getGeneration();
  if (isAccessTokenExpiring()) await refreshAuth();
  if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");

  signal?.throwIfAborted();
  const token = getAccessToken();
  if (!token) throw new Error("ACCESS_TOKEN_MISSING");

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
    const response = await fetch(`/api${endpoint}`, {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        Accept: "text/event-stream",
        Authorization: `Bearer ${token}`,
        "X-Organization-Id": String(organizationId),
        "Idempotency-Key": requestKey,
      },
      body: JSON.stringify(payload),
      signal: controller.signal,
    });
    if (!response.ok) {
      // 스트림 이전의 401/403/409 상태 등은 그대로 전달한다.
      const data = await response.json().catch(() => ({}));
      const error = new Error(data?.detail || `HTTP ${response.status}`);
      error.response = { status: response.status, data };
      throw error;
    }
    if (!response.body) throw new Error("STREAM_BODY_MISSING");

    const reader = response.body.getReader();
    const parser = createSseParser(({ name, data: raw }) => {
      if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");
      if (!["status", "delta", "done", "error"].includes(name)) return;
      const data = JSON.parse(raw);
      if (name === "status") onStatus?.(data);
      else if (name === "delta") onDelta?.(data.text ?? "");
      else if (name === "done") {
        if (!data.result?.user_message || !data.result?.assistant_message) {
          throw new Error("STREAM_INCOMPLETE");
        }
        completed = data.result;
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
  return postConversationStream({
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
  return postConversationStream({
    endpoint: `${BASE}/${conversationId}/messages/stream`,
    organizationId,
    payload: { message, top_k: 3 },
    requestKey,
    onDelta,
    onStatus,
    signal,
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

  return response.data;
}
