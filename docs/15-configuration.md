# 환경변수 및 실행 프로파일

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

기본값은 Compose 선언 기준이며 실제 .env 값은 확인하지 않았다. 다음 플래그는 모두 기본 false이다. 한꺼번에 켜지 말고 의존 조건 및 E2E를 확인한다.

| 변수 | 기본 |
|---|---|
| `FIXOPS_MESSAGING_ENABLED` | false |
| `FIXOPS_NOTIFICATION_CONSUMER_ENABLED` | false |
| `FIXOPS_HOUSEHOLD_BATCH_WAKE_ENABLED` | false |
| `FIXOPS_V4_ASSET_ENABLED` | false |
| `FIXOPS_V4_ASSET_READ_ENABLED` | false |
| `FIXOPS_V4_INVENTORY_ENABLED` | false |
| `FIXOPS_V4_INVENTORY_PUBLISH_ENABLED` | false |
| `FIXOPS_V4_BOOKING_ENABLED` | false |
| `FIXOPS_V4_BOOKING_PUBLISH_ENABLED` | false |
| `FIXOPS_DELEGATED_ADMIN_ENABLED` | false |
| `MCP_TOOLS_ENABLED` | false |
| `BOOKING_TOOLS_ENABLED` | false |
| `WORKORDER_GRPC_ENABLED` | false |
| `KAPT_CATALOG_SYNC_ENABLED` | false |
| `FIXOPS_AUTH_CONSISTENCY_ENABLED` | false |
| `FIXOPS_AUTH_CONSISTENCY_REPAIR_ENABLED` | false |

VERIFICATION_PROVIDER 기본 disabled, EMAIL/SMS provider는 기본 provider에 fallback. SMTP 실제 발송 및 mock 허용 범위는 별도 확인. RabbitMQ password 최소 32자, guest 금지. Redis password 필수. AI_AUTHZ_KEY 필수 선언. Booking Tool은 MCP 및 gRPC 활성화 조건이 있다.

Local Minimal: 필요한 인프라만 기동. Local Full: 전체 Compose와 승인된 플래그. Shared DB: 팀 PostgreSQL만 공유. AWS Demo: 별도 비밀값·네트워크·HTTPS 및 검증된 기능 플래그. 설정 파일을 무단 변경하지 않는다.
