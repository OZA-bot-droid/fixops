# 서비스 간 통신 및 인가

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

| 경계 | 계약 |
|---|---|
| Browser → Gateway | 공개/인증 경로 구분, JWT·SID 검증 |
| Gateway → 업무 서비스 | 외부 위조 신원 헤더 차단, 스코프 검증 |
| 업무 서비스 → Member | 서비스별 자격증명과 업무 권한 확인 |
| AI → MCP | 별도 MCP_SERVICE_KEY, 위임 컨텍스트 및 허용 목록 |
| MCP → WorkOrder | gRPC/REST 조회, 호출자·리소스 인가 |
| Producer → RabbitMQ → Member | 이벤트 신원·스코프·멱등성 |

ASSET_AUTHZ_KEY, WORKORDER_AUTHZ_KEY, INVENTORY_AUTHZ_KEY, AI_AUTHZ_KEY 및 MCP_SERVICE_KEY를 서로 다른 신뢰 경계로 취급한다. 비밀을 사용자 DTO나 LLM 입력에서 수신하지 않는다. 내부 경로 외부 공개 차단, 실패 시 fail closed. 업무 상태와 권한의 원본은 담당 서비스에 유지한다. Member 부하 분산 전 인가 호출량/DB/Redis/커넥션 측정 필요.
