import api from "../../api/client.js";
import {
  getAccessToken,
  getGeneration,
  isAccessTokenExpiring,
  refreshAuth,
} from "../../api/authSession.js";

const BASE = "/ai/conversations";

function orgHeaders(organizationId) {
  return {
    "X-Organization-Id": organizationId,
  };
}

// 대화방 목록 조회
export async function fetchConversations({
  organizationId,
  complexId,
}) {
  const response = await api.get(BASE, {
    headers: orgHeaders(organizationId),
    params:
      complexId == null
        ? {}
        : { complex_id: complexId },
  });

  return response.data;
}

// 새로운 대화방 생성
export async function createConversation({
  organizationId,
  complexId,
}) {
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
  const response = await api.get(
    `${BASE}/${conversationId}`,
    {
      headers: orgHeaders(organizationId),
      signal,
    },
  );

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
  endpoint, organizationId, payload, requestKey, onDelta,
}) {
  const generation = getGeneration();
  if (isAccessTokenExpiring()) await refreshAuth();
  if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");
  const token = getAccessToken();
  if (!token) throw new Error("ACCESS_TOKEN_MISSING");

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 180000);
  let completed = null;
  let streamError = null;
  try {
    const response = await fetch(`/api${endpoint}`, {
      method: "POST",
      credentials: "same-origin",
      headers: {
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
        "Authorization": `Bearer ${token}`,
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
    const decoder = new TextDecoder();
    let buffer = "";
    let eventName = "message";
    let dataLines = [];
    const dispatch = () => {
      if (!dataLines.length) {
        eventName = "message";
        return;
      }
      const data = JSON.parse(dataLines.join("\n"));
      if (getGeneration() !== generation) throw new Error("AUTH_STATE_CHANGED");
      if (eventName === "delta") onDelta?.(data.text ?? "");
      else if (eventName === "done") completed = data.result;
      else if (eventName === "error") {
        streamError = new Error(data.code || "CHAT_STREAM_FAILED");
      }
      eventName = "message";
      dataLines = [];
    };
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      // CRLF and split UTF-8 chunks are handled across read() boundaries.
      buffer = buffer.replace(/\r\n/g, "\n");
      let newline;
      while ((newline = buffer.indexOf("\n")) !== -1) {
        const line = buffer.slice(0, newline);
        buffer = buffer.slice(newline + 1);
        if (!line) dispatch();
        else if (line.startsWith("event:")) eventName = line.slice(6).trim();
        else if (line.startsWith("data:")) dataLines.push(line.slice(5).trimStart());
      }
    }
    buffer += decoder.decode();
    if (buffer) {
      for (const line of buffer.split("\n")) {
        if (!line) dispatch();
        else if (line.startsWith("event:")) eventName = line.slice(6).trim();
        else if (line.startsWith("data:")) dataLines.push(line.slice(5).trimStart());
      }
    }
    if (streamError) throw streamError;
    if (!completed) throw new Error("STREAM_INCOMPLETE");
    return completed;
  } finally {
    clearTimeout(timeout);
    controller.abort();
  }
}

export function startConversationStream({
  organizationId, complexId, message, requestKey, onDelta,
}) {
  return postConversationStream({
    endpoint: `${BASE}/start/stream`,
    organizationId,
    payload: { complex_id: complexId, message, top_k: 3 },
    requestKey,
    onDelta,
  });
}

export function sendConversationMessageStream({
  organizationId, conversationId, message, requestKey, onDelta,
}) {
  return postConversationStream({
    endpoint: `${BASE}/${conversationId}/messages/stream`,
    organizationId,
    payload: { message, top_k: 3 },
    requestKey,
    onDelta,
  });
}

// 대화방 삭제
export async function deleteConversation({
  organizationId,
  conversationId,
}) {
  await api.delete(
    `${BASE}/${conversationId}`,
    {
      headers: orgHeaders(organizationId),
    },
  );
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
