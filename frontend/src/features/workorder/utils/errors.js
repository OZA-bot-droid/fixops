import { errorCode, explainError } from "../../../api/errors";

export function message(e) {
  const c = errorCode(e);
  return (
    {
      UNAUTHENTICATED: "인증이 필요합니다. 로그인 상태를 확인하세요.",
      ORG_ACCESS_DENIED: "현재 조직·단지·세대 또는 업무 접근 권한이 없습니다.",
      SESSION_NOT_ACTIVE: "인증 세션이 종료되었습니다. 다시 로그인하세요.",
      SESSION_STORE_UNAVAILABLE: "인증 세션 저장소에 연결할 수 없습니다.",
      DEPENDENCY_UNAVAILABLE:
        "연동 서비스에 연결할 수 없습니다. 잠시 후 다시 시도하세요.",
      BOOKING_CONFLICT:
        "예약이 중복되었거나 이미 활성 예약이 있습니다. 최신 정보를 확인하세요.",
      RESOURCE_VERSION_CONFLICT:
        "다른 사용자가 작업을 변경했습니다. 상세 정보를 다시 조회하세요.",
      RESOURCE_LOCK_CONFLICT:
        "다른 요청이 처리 중입니다. 잠시 후 다시 조회하세요.",
      INVALID_STATE_TRANSITION:
        "현재 상태에서는 처리할 수 없습니다. 최신 정보를 확인하세요.",
      IDEMPOTENCY_KEY_REUSE:
        "요청 키와 내용이 일치하지 않습니다. 관리자에게 확인하세요.",
    }[c] ||
    (e?.response || !e?.message
      ? explainError(e)
      : e.message === "AUTH_STATE_CHANGED"
        ? explainError(e)
        : e.message)
  );
}
