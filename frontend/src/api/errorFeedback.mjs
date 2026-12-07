// Pure presentation policy; never retries a request or changes authentication.
const statusMessages = {
  400: '입력값을 확인해 주세요.', 401: '인증 상태를 확인해 주세요. 필요한 경우 다시 로그인해 주세요.',
  403: '현재 조직·단지의 접근 권한을 확인해 주세요.', 404: '요청한 정보를 찾을 수 없습니다. 최신 목록을 확인해 주세요.',
  408: '요청 시간이 초과되었습니다. 처리 결과를 먼저 확인해 주세요.',
  409: '현재 데이터 상태가 변경되었을 수 있습니다. 최신 정보를 확인해 주세요.',
  413: '파일 또는 요청 크기 제한을 초과했습니다.', 422: '입력값 또는 검증 결과를 확인해 주세요.',
  429: '요청 횟수 제한에 도달했습니다. 잠시 후 다시 시도해 주세요.',
  500: '서버 오류가 발생했습니다. 처리 결과를 확인해 주세요.',
  502: '연결된 서비스의 응답을 받지 못했습니다. 처리 결과를 확인해 주세요.',
  503: '서비스를 일시적으로 이용할 수 없습니다. 잠시 후 상태를 확인해 주세요.',
  504: '서버 응답 시간이 초과되었습니다. 처리 결과를 먼저 확인해 주세요.',
};
export function fallbackErrorMessage(error) {
  if (['ECONNABORTED','ETIMEDOUT'].includes(error?.code)) return statusMessages[408];
  if (error?.code === 'ERR_CANCELED') return '요청이 취소되었습니다.';
  if (!error?.response) return '서버 연결 또는 요청 상태를 확인해 주세요.';
  const status = error.response.status;
  return Object.hasOwn(statusMessages, status) ? statusMessages[status] : '요청을 처리할 수 없습니다. 잠시 후 상태를 확인해 주세요.';
}
export function canAcknowledgeOutcome({blocked, busy, confirmed, lookupError} = {}) {
  return blocked === true && !busy && confirmed === true && !lookupError;
}
