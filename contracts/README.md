# FixOps contracts

- REST 응답: `success,data,timestamp` 또는 `success:false,error,traceId,timestamp`, 실제 HTTP 상태 코드 사용.
- `openapi/`: 서비스 담당자가 검토한 스키마만 반영한다. 모든 구현 API가 OpenAPI에 포함되어 있다고 가정하지 않는다.
- `proto/`: gRPC 계약. 활성화 및 실제 지원 범위는 서비스 구현과 설정 기준이다.
- 오류 계약: `docs/04_FixOps_API_오류_계약_v1.1.md` 및 최신 단계별 변경 문서. `contracts/error-codes.md`는 공식 오류 계약이 아니다.
- 조직 ID, 단지 ID, 위치 ID는 별도 식별자이며 서버에서 검증한다. 세대 계정은 현재 입주 버전까지 검증한다.
- Phase 6.6에서 폐기된 개인 입주민 등록 계약보다 [최신 정책](../docs/phase-66g-fresh-install.md)이 우선한다.
