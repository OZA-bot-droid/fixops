# WorkOrder / Booking MCP 연동 가이드 (팀원 B → AI 담당)

상태: 3-1~3-5 중 팀원 B의 Java/Python/MCP Tool 구현 및 로컬 회귀 테스트 완료. AI Service 및 사용자 확인 UI는 별도 팀원 연동 범위. 이 문서는 호출 계약 전달용이며 AI 코드를 적용하지 않는다.

## 1. 아키텍처와 책임

```text
AI Service (실제 사용자 JWT, 현재 조직/단지, Tool allowlist)
    │ Streamable HTTP /mcp
    ▼
MCP Server (:8090, private network)
    ├─ Report/WorkOrder 조회 11개 → REST → WorkOrder :8083
    ├─ Booking 조회 9개 → gRPC ScheduleQueryService → WorkOrder :9093
    └─ 승인된 Booking 변경 gateway 1개
       → gRPC ScheduleCommandService (CreateSchedule/CancelSchedule)
          → Java 최종 권한, 증표, 멱등성 및 DB 검증
```

| 계약 | 경로 |
|---|---|
| 신고 4개 | [report-tools.md](../contracts/mcp/report-tools.md) |
| 작업지시 7개 | [workorder-tools.md](../contracts/mcp/workorder-tools.md) |
| 예약 조회 9개 + 변경 gateway 1개 | [booking-tools.md](../contracts/mcp/booking-tools.md) |
| gRPC wire 계약 | [schedule.proto](../contracts/proto/fixops/schedule/v1/schedule.proto) |
| 핵심 REST 명세 | [workorder.yaml](../contracts/openapi/workorder.yaml) |
| 테스트 현황 | [workorder-mcp-test-result.md](workorder-mcp-test-result.md) |
| 3-7 이름 연동 | [workorder-mcp-name-enrichment.md](workorder-mcp-name-enrichment.md) |

AI 모델에 제공하는 Tool은 읽기 20개 중 해당 권한에 한정한다. execute_confirmed_booking은 MCP 등록은 되어 있지만 모델의 자동 발견/호출 목록에서 제외한다. 코드상의 등록과 사용자/모델의 사용 허가는 별개다. 신고/작업지시 데이터 변경, 방문 완료, 예약 협의 기능은 AI Tool로 제공하지 않는다. 기존 화면 REST 기능은 변경하지 않는다.

## 2. 실행 설정 및 인증

### 로컬/Compose

| 다음 설정 | 용도/범위 |
|---|---|
| MCP_SERVER_URL | AI→MCP: http://localhost:8090/mcp (로컬), http://mcp:8090/mcp (Compose) |
| MCP_SERVICE_KEY | AI↔MCP 전용 인증키 |
| WORKORDER_SERVICE_URL | MCP REST: http://localhost:8083 또는 http://workorder:8083 |
| WORKORDER_GRPC_TARGET | MCP→Java: 127.0.0.1:9093 또는 workorder:9093 |
| WORKORDER_GRPC_ENABLED | gRPC 서버/클라이언트 활성화 |
| WORKORDER_GRPC_SERVICE_KEY | MCP↔Java gRPC 인증키 |
| BOOKING_TOOLS_ENABLED | Booking Tool 사용 허가 |
| MCP_TOOLS_ENABLED | AI 측 MCP 연결 활성화 |
| WORKORDER_GRPC_CONFIRMATION_KEY | AI(서명)↔Java(검증)의 별도 공유 Base64 키. Java property fixops.grpc.confirmation-key와 동일 값으로 매핑 |

3-2 로컬에서 추가한 command 활성화 플래그는 실제 코드에 따라 설정한다. 원격 버전과 로컬 최종 구현이 같지 않을 수 있으므로 이름은 추정하여 덮어쓰지 않는다. AI 연동안의 WORKORDER_READ_TOOLS_ENABLED, BOOKING_CONFIRMATION_ENABLED는 3-5 전체 패치에 제안된 AI 측 플래그이며 MCP 선택 적용만으로 생기지 않는다. 키는 각 서비스에 필요한 것만 주입, 실제 값을 Git이나 문서에 넣지 않는다. 평문 내부 gRPC는 격리된 로컬/Compose 개발 경계에서만 사용하며 운영 전 TLS 및 서비스 네트워크 검토 필요.

### AI → MCP 헤더 (Tool 인자 아님)

```text
Authorization: Bearer <user JWT>
X-FixOps-MCP-Key: <AI-MCP service key>
X-Organization-Id: 1
X-Complex-Id: 3
```

단지 없는 조직 범위면 X-Complex-Id 생략. 현재 단지가 있어야 하는 조직에서 의도적으로 생략하지 않는다. parse_delegation은 키/헤더 형식과 scope를 검증하지만 JWT의 최종 실제 인증/인가 및 현재 권한은 Java→Member가 책임진다. REST에는 사용자 Bearer 및 필요한 조직·단지 query만 전달한다. gRPC metadata는 x-fixops-service=mcp, x-fixops-service-key, authorization, x-organization-id, 선택 x-complex-id. 조직·단지·유저·권한을 모델 입력으로 받지 않는다. AI 및 MCP 모두 이름/ID를 추측해 조회·변경하지 않는다.

## 3. 조회 연동과 응답 검증

- 조회 Tool별 Pydantic 입력 allowlist 사용. 모델의 URL/헤더/role/scope 직접 주입 금지.
- 3-4 신규 Tool은 `ok/data/meta`, `meta.sourceService=workorder`, `visibility=complex|organization`, `checkedAt`, `resourceType`, `organizationId/complexId`, `resourceId|resourceIds`. 이전 WorkOrder 3개는 meta 일부가 없으므로 구분한다. Asset/Inventory 계약을 그대로 복사하지 않는다.
- Booking 확장 Tool의 응답/필터 구조는 로컬 3-3 소스 및 실제 tools/list 결과로 확정. 기존 availability의 meta.operation=BOOKING_WRITE는 예약 생성 권한 검증 의미이지 변경 실행이 아니다.
- REST 원본은 success/data/timestamp 또는 success=false/error/traceId/timestamp. MCP 실패는 ok=false/error.code/error.retryable. 실제 REST/Proto의 필드를 모두 LLM에 전달하지 말고 승인된 projection만 사용한다.
- AI는 조회 결과를 독립 검증하고, 결과가 과거 대화·요약·replay·SSE에 재사용되면 현재 권한 다시 확인. 권한 변경 또는 조회 실패 시 과거 답변을 그대로 제공하지 않는다.
- role은 Tool 제공 범위를 줄이는 보조 기준이며 서버 인가를 대체하지 않는다. ADMIN은 관리 범위, TECHNICIAN은 현재 배정/접수 가능한 대상, USER는 소유한 신고/예약 등 Java 정책 범위. 세대 계정은 현재 점유 버전까지 따로 검증하며 기존 AI 접근 정책을 임의 확대하지 않는다.
- 3-4 신규 REST 오류: 400 INVALID_INPUT, 401 UNAUTHENTICATED, 403 ORG_ACCESS_DENIED, 404 RESOURCE_NOT_FOUND, 429 RATE_LIMITED, 5xx/연결 오류 DEPENDENCY_UNAVAILABLE. legacy WorkOrder는 일부 다르게 매핑. gRPC 오류는 booking 계약 참조. 403 이후 다른 API 또는 권한으로 fallback 금지. 조회 결과 없음과 권한/연결 오류를 구분한다.

## 4. 사용자 최종 확인 및 서명 계약

### 승인 흐름 (AI 담당 개발 사항)

1. 모델은 예약 가능 시간/상세 조회만 한다. 결과와 실제 작업지시 또는 예약 ID를 사용자에게 표시.
2. AI 서버에서 확인 요청을 별도 저장하고, 대상/시간/사유/조직/단지/사용자 ID를 결합한다. 만료시간과 1회용 확인 상태를 관리한다.
3. 사용자에게 변경 내용을 미리 보여주고 명시적인 버튼 확인을 받는다. 채팅 텍스트만으로 자동 실행하지 않는다.
4. 인증 세션, 권한, 대상, 예약 가능 여부 및 취소 가능 여부 재검증. 변경된 요청은 새로 확인.
5. 확인 요청을 원자적으로 선점하고 서버에서 idempotencyKey 및 확인 증표 서명 생성. 모델/브라우저에 토큰/서명 키 전달 금지.
6. AI 서버가 `execute_confirmed_booking` 호출. Python은 해당 command RPC로만 전송. Java의 검증 이후 실제 저장.
7. 실제 성공 receipt 확인; timeout/응답 유실은 결과 불명. 자동 재시도 대신 현재 예약 목록/상세로 대조.

3-5 전체 미적용 AI 연동안은 5분 확인 요청 및 2분 증표, DB row 단위 중복 방지와 /api/ai/booking-confirmations/prepare, /{proposal_id}/confirm을 제안했다. 이는 팀원 B의 선택 적용에는 포함되지 않으며 AI 담당자가 현 구조와 합의한다.

### 서명 규격

Java BookingConfirmationVerifier 원격 확인본 기준:
- `fixops.grpc.confirmation-key` 설정: 표준 Base64 디코딩 후 32바이트 이상 비밀키.
- token = `expiresAt.signature` (만료 epoch seconds, HMAC-SHA256의 Base64 URL-safe no padding, 43자).
- expiresAt은 현재보다 미래이며 Java 검사상 최대 300초. 권장 발급 120초.
- 각 필드는 Java String.length() 기준 UTF-16 code unit 길이 + ":" + 문자열. null은 "-1:". 이어붙인 후 UTF-8 bytes.
- 요청 hash: SHA256(encode(fields).UTF-8).lowercase hex. 등록 fields=(workOrderId,startAt,endAt,normalizeReason(reason)); 취소 fields=(scheduleId,normalizeReason(reason)). Java Instant.toString() 형태를 사용한다. 빈 사유/null, Java trim/정규화 결과가 반드시 payload와 일치해야 한다.
- 서명 payload = encode("FIXOPS_BOOKING_CONFIRMATION_V1", operation, actorId, organizationId, complexId, resourceId, requestKey, requestHash, expiresAt).
- operation은 CREATE_SCHEDULE 또는 CANCEL_SCHEDULE. 등록 resourceId는 workOrderId. **취소 resourceId=scheduleId는 3-5 연동안 기준이며 원격에는 최종 3-2-10 cancel verifier 연결이 없으므로 로컬 Java의 실제 verify/requireValid 호출 인자 확인 필수.** requestKey는 동일 idempotencyKey.
- JWT와 current scope는 검증된 값 사용. 모델이나 브라우저가 actor/org/complex/hash/토큰을 임의 조작할 수 없게 한다.
- 같은 요청의 idempotencyKey를 변경하여 재실행하지 않는다. 서로 다른 요청에 같은 키를 재사용하지 않는다. token 유효기간을 1회 실행 보장의 대체로 쓰지 않는다.

서명 계약의 Java/Python 독립 테스트 벡터는 이전 3-5 패치의 ai-service/tests/test_booking_confirmation_contract.py에 포함되어 있다. 실제 로컬 취소 signer와 end-to-end 검증 후 기능 활성화.

## 5. 인계 전 확인 목록

- MCP 서버 실행: 프로젝트 루트 `python scripts/dev.py python mcp`, Java `python scripts/dev.py run workorder`.
- 3-4/3-5 MCP 파일, 3-2/3-3 구현과 테스트를 같은 브랜치에 반영. 3-3 신규 Python 파일이 원격에서 보이지 않았으므로 팀원 B가 최종 코드 업로드 여부 확인.
- Proto 생성물은 프로젝트 규칙(Docker/로컬 생성)에 맞춰 처리. 계약의 원본은 schedule.proto.
- AI에서 MCP SDK tools/list 호출로 Tool name/inputSchema/필수값/기본값 검증. 총 제공 대상 21개이며 전체 서버에는 Asset/Inventory 등 다른 Tool도 존재.
- 사용자 JWT를 사용한 실제 호출: 타 조직/단지 차단, 역할·현재 배정·신고 소유권 및 세대 점유 버전 검증.
- 실제 Java↔MCP command: 미확인/만료/변조/교차 scope/중복 요청, 예약 충돌 및 네트워크 실패 검증.
- AI 모델에 command가 노출되지 않음, 사용자 확인 취소 시 DB 변경 없음, 실제 성공 시 최신 예약 상태 조회.
- AI Service/Frontend 코드는 AI 담당자와 합의 후 변경. 팀 통합 전 완료로 간주하지 않는다.
