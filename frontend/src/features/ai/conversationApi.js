import api from "../../api/client.js";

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
