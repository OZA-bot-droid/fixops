import { fallbackErrorMessage } from "./errorFeedback.mjs";
const messages = {
  EMAIL_VERIFICATION_REQUIRED: "이메일 인증을 먼저 완료해 주세요.",
  INVALID_CREDENTIALS: "아이디 또는 이메일과 비밀번호를 확인해 주세요.",
  LOGIN_ID_ALREADY_EXISTS: "이미 등록된 아이디입니다.",
  LOGIN_ID_ALREADY_REGISTERED: "이미 아이디가 등록되어 있습니다.",
  ACCOUNT_IDENTIFIER_CONFLICT: "이메일 또는 아이디가 이미 등록되어 있습니다.",
  EMAIL_ALREADY_EXISTS: "이미 등록된 이메일입니다.",
  INVALID_INPUT: "입력값을 확인해 주세요.",
  RATE_LIMITED: "요청 횟수 제한에 도달했습니다. 잠시 후 다시 시도해 주세요.",
  ORG_ACCESS_DENIED: "해당 조직 또는 단지에 접근할 권한이 없습니다.",
  PLATFORM_ADMIN_REQUIRED: "플랫폼 관리자 권한이 필요합니다.",
  BUILDING_MANAGEMENT_VERIFICATION_REQUIRED:
    "단지 관리권 심사를 먼저 완료해 주세요.",
  COMPLEX_ADDRESS_REVIEW_REQUIRED: "동일 주소의 다른 단지를 확인해 주세요.",
  COMPLEX_ALREADY_REGISTERED: "이미 관리 중인 단지입니다.",
  ASSET_CODE_ALREADY_EXISTS:
    "같은 조직·단지 범위에서 이미 사용 중인 설비코드입니다.",
  ASSET_CATEGORY_INDUSTRY_MISMATCH:
    "선택한 카테고리와 설치 위치의 산업 유형이 일치하지 않습니다.",
  INVALID_ASSET_CATEGORY_CODE:
    "카테고리 약어는 영문 대문자와 숫자 1~12자로 입력해 주세요.",
  ASSET_CATEGORY_CODE_ALREADY_EXISTS:
    "같은 조직에 이미 사용 중인 카테고리 약어입니다.",
  INVALID_SITE_CODE: "단지 식별 코드 형식이 올바르지 않습니다.",
  COMPLEX_REQUIRED: "공동주택 단지를 선택해 주세요.",
  FACTORY_BUSINESS_REGISTRATION_NUMBER_REQUIRED:
    "공장 위치에 사업자등록번호 10자리를 먼저 등록해 주세요.",
  FACTORY_BUSINESS_REGISTRATION_NUMBER_ONLY:
    "사업자등록번호는 공장 최상위 위치에만 등록할 수 있습니다.",
  INACTIVE_LOCATION: "비활성 위치에는 설비를 등록할 수 없습니다.",
  ROSTER_IMPORT_CONFLICT: "명부 상태가 변경되었거나 누락 확인이 필요합니다.",
  ROSTER_VALIDATION_FAILED: "명부 검증 결과를 확인해 주세요.",
  PAYLOAD_TOO_LARGE: "파일 크기 제한을 초과했습니다.",
  DEPENDENCY_UNAVAILABLE:
    "연결된 서비스를 이용할 수 없습니다. 잠시 후 다시 시도해 주세요.",
  SESSION_STORE_UNAVAILABLE:
    "인증 서버를 이용할 수 없습니다. 잠시 후 다시 시도해 주세요.",
  INTERNAL_ERROR: "서버 오류가 발생했습니다.",
};
export function errorCode(error) {
  return (
    error?.response?.data?.error?.code ?? error?.response?.data?.code ?? null
  );
}
export function explainError(error) {
  const code = errorCode(error);
  if (code && Object.hasOwn(messages, code)) return messages[code];
  if (
    [
      "AUTH_STATE_CHANGED",
      "AUTH_GENERATION_CHANGED",
      "AUTH_SESSION_CHANGED",
    ].includes(error?.message)
  )
    return "인증 상태가 변경되었습니다. 다시 시도해 주세요.";
  return fallbackErrorMessage(error);
}
