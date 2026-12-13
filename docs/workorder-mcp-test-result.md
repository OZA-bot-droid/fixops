# WorkOrder / Booking MCP 개발 및 테스트 결과

기준: 사용자 제공 로컬 테스트 로그(2026-12-13 KST 기준), feature/workorder-mcp 개발 로드맵 3-2~3-5. 팀원 B의 MCP Tool 생성·회귀 테스트 결과를 기록한다. GitHub CI 전체 상태 및 실제 서비스 통합 성공을 주장하지 않는다.

## 1. 개발 범위 및 현황

| 단계 | 검증 결과 |
|---|---|
| 3-2 Java gRPC 서버 | query RPC 9개, command RPC 2개. Java 컴파일 및 회귀 테스트 성공 |
| 3-3 Python gRPC | booking client 및 query tool 확장, command executor 구현; 로컬 회귀 통과 |
| 3-4 Report/WorkOrder REST | 신규 조회 8개 + 기존 3개 유지; 전체 329개, subtests 41개 통과 |
| 3-5 MCP 범위만 선택 적용 | execute_confirmed_booking 1개 + 신규 테스트 2개; 전체 331개, subtests 41개 통과 |
| AI 연동 및 사용자 확인 UI | 다른 담당자와 연동 및 종단 간 검증 필요 |

총 제공 대상: 신고 4 / 작업지시 7 / 예약 조회 9 / 예약 변경 내부 gateway 1 = 21개. 기존 Inventory/Asset Tool 수는 이 합계에 포함되지 않는다.

## 2. Java 결과

사용자가 보고한 3-2-11 구성: 조회 RPC 42, 확인 증표 15, 예약 변경 서비스 8, 예약 변경 RPC 13, 기존 Booking 회귀 16 = 94개. 이전 Gradle 전체 테스트 로그는 BUILD SUCCESSFUL. 94는 해당 묶음 구성 기준이며 전체 WorkOrder 테스트 건수가 아니다. 최종 전체 XML 합계는 제공되지 않았다.

```powershell
cd C:\dev\fixops\workorder-service
.\gradlew.bat clean test
```

주요 테스트 클래스:
- ScheduleGrpcServiceTest: 조회, scope, 잘못된 ID/입력/응답, gRPC 인증 및 오류.
- BookingConfirmationVerifierTest: 확인 증표 계약.
- BookingGrpcMutationTest: 예약 변경 서비스.
- ScheduleCommandGrpcServiceTest: 변경 RPC.
- BookingHttpAuthorizationTest 및 기존 Booking 권한/알림 회귀.

Deprecated/Unchecked 경고가 보고되었으나 BUILD SUCCESSFUL. 운영 배포 전 별도 점검 가능.

## 3. MCP 결과

| 실행 | 테스트 | 결과 | 시간 |
|---|---:|---|---:|
| 3-4 전체 | 329 + 41 subtests | 모두 통과 | - |
| 3-5 신규 gateway | 2 | 2 passed | 0.48s |
| 3-5 전체 | 331 + 41 subtests | 331 passed, 41 subtests passed | 1.91s |

전체 실행에 신규 2개가 포함되어 있으므로 333개로 합산하지 않는다.

```powershell
cd C:\dev\fixops\mcp-server
uv run --locked python -m pytest tests/test_booking_confirmed.py -v
uv run --locked python -m pytest -v
```

로그 최종 행: `331 passed, 41 subtests passed in 1.91s`.
신규 단독: `2 passed in 0.48s`.

| 테스트 | 주요 검증 | 상태 |
|---|---|---|
| test_schedule_grpc_client.py / test_schedule_grpc_integration.py | 기존 availability 및 실제 테스트 gRPC channel | PASS |
| test_grpc_error_mapper.py / test_schedule_grpc_executor.py | 오류 매핑과 실행 결과 | PASS |
| test_booking_grpc_client.py | 확장 RPC, 입력/응답 검증, command/query 분리 | PASS |
| test_booking_extended.py | 확장 Tool 등록/위임, command test channel, timeout 결과 대조 | PASS |
| test_workorder_read_client.py / test_workorder_read_tools.py | REST 조회 8개, 범위, 응답, 이력 재검증 및 오류 | PASS |
| test_booking_confirmed.py::ConfirmedToolTest::test_invalid_combination_does_not_dispatch | 잘못된 변경 인자 전달 차단 | PASS |
| test_booking_confirmed.py::ConfirmedToolTest::test_private_gateway_passes_confirmation_and_key | 승인 토큰 및 멱등성 키 executor 전달 | PASS |
| 기존 Asset/Inventory 등 MCP 테스트 | 기존 기능 회귀 | PASS |

pytest-asyncio의 asyncio_default_fixture_loop_scope 미설정 경고는 테스트 실패가 아니다. 이 문서 작성 단계에서 기존 설정이나 로직은 수정하지 않는다.

## 3-7 이름 연동 변경 검증

3-7 패치 작성 환경에서 REST MockTransport 테스트 17개 및 자원 표시 이름 테스트 5개 성공. Python 문법 검사, 패치 clean apply/reverse 검사 성공. 신규 Java/gRPC 및 기존 전체 회귀 테스트는 로컬에서 수행 후 결과 기록. 331개는 3-5의 과거 결과로 3-7 통과 건수가 아니다. [3-7 계약](workorder-mcp-name-enrichment.md).

## 4. 미검증 항목과 최종 승인 조건

- 신규 gateway 2개는 executor mock 기반이므로 실제 사용자 확인/Java DB 저장을 증명하지 않는다.
- Python gRPC channel 테스트의 성공은 실제 운영 Java-Python-Member-DB 종단 간 통합 검증과 다르다.
- AI Service 연동, 모델 allowlist, 실제 확인 UI, Java 취소 증표 resourceId/hash 계약, 중복 실행·timeout 후 DB 대조, 역할 및 점유 권한 end-to-end: 미검증.
- 원격 브랜치에서 3-3 추가 Python 클래스 전체와 로컬 최종 cancellation 코드를 확인하지 못했다. 사용자 로컬 소스/Tools List 및 실제 응답과 계약 문서 대조 후 인계 확정.
- 운영 TLS/내부 접근 경계 및 GitHub CI 전체 결과는 별도 확인.

본 문서는 기존 사용자 로그 기반의 기록이며 새 테스트를 실행했다고 주장하지 않는다.
