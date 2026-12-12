# 장애 대응 및 복구

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

| 장애 | 우선 확인 | 복구 원칙 |
|---|---|---|
| Member/Redis | health, 세션, DB pool | 인증 우회 금지, 원인 제거 후 재검증 |
| PostgreSQL | 연결·디스크·migration | 백업 및 복구 검증, 임의 repair 금지 |
| RabbitMQ | broker, queue, outbox, DLQ | 원인 해결 후 멱등 재처리 |
| AI migration | exit code, Alembic, vector | 버전·접속 설정 수정 후 재실행 |
| MCP/gRPC | flag, credential, deadline | 인가 오류 우회 금지 |
| UI | network/traceId, Guard | 요청 결과 확인 후 중복 실행 방지 |

`docker compose ps -a`, `docker compose logs --tail=200 <service>`로 시작한다. 비밀·주민 정보는 로그 공유 전 제거. 기존 DB 볼륨 삭제는 복구 절차가 아니다. 운영 배포의 장애 대응 책임자 및 복구 목표는 승인 후 기입한다.
