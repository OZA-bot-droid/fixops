import {
  errorCode,
  explainError,
} from "../../../api/errors.js";

const messages = {
  // AI Service
  AI_PROVIDER_UNAVAILABLE:
    "AI 서비스를 일시적으로 사용할 수 없습니다.",

  MCP_CONNECTION_UNAVAILABLE:
    "MCP 서비스를 일시적으로 사용할 수 없습니다.",

  DATABASE_POOL_UNAVAILABLE:
    "데이터베이스 연결이 일시적으로 부족합니다.",

  DUPLICATE_DOCUMENT:
    "동일한 PDF가 이미 등록되어 있습니다.",

  // SSE 오류
  REQUEST_IN_PROGRESS:
    "이미 요청을 처리하고 있습니다.",

  IDEMPOTENCY_KEY_REUSE:
    "기존 요청과 내용이 일치하지 않습니다.",

  CHAT_CONFLICT:
    "대화 상태가 변경되었습니다.",

  AI_TIMEOUT:
    "AI 응답 시간이 초과되었습니다.",

  CHAT_STREAM_FAILED:
    "AI 응답 생성에 실패했습니다.",

  INVALID_REQUEST:
    "요청 내용을 확인해 주세요.",

  ACCESS_DENIED:
    "요청한 기능에 접근할 권한이 없습니다.",

  UNAUTHENTICATED:
    "로그인이 필요하거나 인증이 만료되었습니다.",

  RESOURCE_NOT_FOUND:
    "요청한 리소스를 찾을 수 없습니다.",

  // Frontend에서 발생하는 오류
  STREAM_TOTAL_TIMEOUT:
    "AI 응답 시간이 초과되었습니다.",

  STREAM_IDLE_TIMEOUT:
    "AI 응답이 지연되고 있습니다.",

  STREAM_INCOMPLETE:
    "AI 응답이 정상적으로 완료되지 않았습니다.",

  STREAM_BODY_MISSING:
    "AI 응답을 수신하지 못했습니다.",

  ACCESS_TOKEN_MISSING:
    "로그인이 필요합니다.",

  INVALID_DOCUMENT_LIST:
    "문서 목록을 불러오지 못했습니다.",
};

export function getAIErrorMessage(error) {
  const serverMessage = error?.response?.data?.error?.message;

  if (
    typeof serverMessage === "string" &&
    serverMessage.trim()
  ) {
    return serverMessage;
  }

  const code =
    errorCode(error) ??
    error?.code ??
    error?.message;

  if (code && Object.hasOwn(messages, code)) {
    return messages[code];
  }

  // 기존 SSE에서 공통 오류 코드만 전달하는 경우
  if (code && !error?.response && typeof error?.retryable === "boolean") {
    return explainError({
      message: error?.message,
      response: {
        data: {
          error: { code },
        },
      },
    });
  }

  return explainError(error);
}

export function getDocumentErrorMessage(error, fallback) {
  const status = error?.response?.status;
  const message = error?.response?.data?.error?.message;

  if (status === 422) {
    return (
      typeof message === "string" &&
      message.trim() &&
      message !== "입력값을 확인해 주세요."
        ? message
        : "PDF 파일 형식이나 내용을 확인해 주세요."
    );
  }

  if (status === 413) {
    return "PDF 파일은 10MB 이하만 업로드할 수 있습니다.";
  }

  if (status === 403) {
    return "해당 문서를 관리할 권한이 없습니다.";
  }

  if (status === 503) {
    return "서버 연결에 문제가 있습니다. 잠시 후 다시 시도해 주세요.";
  }

  return error?.response || error?.code
    ? getAIErrorMessage(error)
    : fallback;
}
