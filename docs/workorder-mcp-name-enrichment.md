# WorkOrder MCP 표시 이름 연동 (3-7)

이 문서는 3-7 구현 계약 변경분이다. 기존 3-6 문서가 있다면 이름 반환 부분은 본 변경분으로 보완한다. 실제 전체 테스트가 성공한 뒤 최종 검증 상태를 기록한다.

## 조회 응답 추가 필드

| Tool 그룹 | 추가 필드 |
|---|---|
| list_reports, list_my_reports, get_report, get_my_report | reportedByName, reviewedByName |
| search_work_orders, get_my_work_orders, get_work_order, list_work_orders, list_my_work_orders | reportedByName, assignedToName |
| get_work_order_status_history | changedByName |
| get_work_order_assignment_history | fromTechnicianName, toTechnicianName, changedByName |
| list_schedules, list_my_schedules, list_requested_schedules, get_schedule, get_work_order_schedules | technicianName, requestedByName |
| get_report_booking_context | technicianName |
| execute_confirmed_booking | schedule의 technicianName, requestedByName (조회가 아닌 기존 승인된 결과) |

표시 이름은 nullable string(최대 200자). 미배정, 권한 범위에서 이름을 찾을 수 없음, 표시용 조회 장애 등으로 이름이 비어 있을 수 있다. null을 특정 사용자 이름이나 미배정이라고 임의 해석하지 않는다. 기존 응답 봉투와 ID 정책은 유지한다. 기존에 비노출하던 신고자/등록자/담당자/변경자 ID, 토큰, 이메일, 전화번호 등은 추가하지 않는다.

예약 가능 시간 후보, 신고 예약 상태/시간 이력, 예약 제한일은 이름 연동 범위에서 제외한다. 예약 협의 기능을 부활시키지 않는다.

## 권한 및 일괄 조회

- 기존 WorkOrder/Booking 소유권 및 역할 인가 후 Java에서 기존 Member 내부 member-names API를 호출한다.
- 목록은 정확히 동일한 조직·단지·장소 범위로 묶고, 한 범위에서 회원 ID를 중복 제거해 최대 50명씩 요청한다. 호출자 간 캐시를 사용하지 않는다.
- 목록/배정 이력에서 부가적 이름 조회가 403 또는 의존 서비스 장애로 실패하면 해당 범위의 이름만 누락된다. 기본 업무 데이터 조회의 인가는 그대로 유지한다. 401과 입력 오류는 숨기지 않는다. 상세 조회 기존 오류 처리는 변경하지 않는다.
- 이름은 조회 시점의 현재 표시 이름이다. 과거 이력의 표시 이름을 당시 이름으로 보장하지 않는다.
- 예약 gRPC는 기존 필드 번호 유지: ScheduleItem의 22, 23 및 ReportBookingContextResponse의 19에 optional string을 추가한다. 기존 Java 및 Python 생성 코드는 반드시 재생성한다.
- 예약 등록/취소 실행 정책 및 서명 증표, idempotency key 검증은 변경하지 않는다.

## 선택: 작업 위치 및 설비 이름

루트 .env 또는 MCP 프로세스 환경 변수에 다음을 추가하면 사용 가능하다.

```dotenv
WORKORDER_RESOURCE_LABELS_ENABLED=true
```

기본값 false. 활성화 시 유효하게 조회된 레코드의 locationId/assetId에 대해 기존 Asset 서비스의 /api/locations 및 /api/assets를 원래 사용자 JWT로 호출해 locationName/assetName을 추가한다. Asset 서비스 자체에 대한 변경은 없다. 별도 Asset 인가와 응답의 조직·단지·ID 및 설비 위치 일치를 확인한다. 직원 장소 목록이 거부되는 경우에는 이미 인가된 업무 레코드의 정확한 위치에 대해서만 별도 세대 API /api/locations/household-unit의 소유권 검증을 받는다(최대 20개). 업무 데이터 인가가 거부된 경우에는 이 코드가 호출되지 않는다. Asset 조회 권한이 없거나 조회 실패 시 null이며, 별도의 임의 ID 검색 Tool은 노출하지 않는다.

예약 업무 호출 자체는 계속 gRPC이고, 부가적인 장소/설비 표시는 Asset REST이다. 작업지시/신고는 기존 REST를 유지한다. 총 Asset 조회 시간은 asset_timeout_seconds 설정 이내이며, 새로운 권한을 부여하지 않는다. 예약 변경 RPC 종료 뒤 추가 Asset 호출은 수행하지 않는다.

## 로컬 검증 (Windows PowerShell, fixops 루트)

```powershell
cd workorder-service
.\gradlew.bat clean test
cd ..\mcp-server
uv run --locked --group dev python -m grpc_tools.protoc -I../contracts/proto --python_out=. --pyi_out=. --grpc_python_out=. ../contracts/proto/fixops/schedule/v1/schedule.proto
uv run --locked python -m pytest -v
```

생성 코드 Git 추적 여부는 기존 프로젝트 규칙을 따른다. 실행 전 기존 테스트 설정의 키/환경값 유지. MCP 및 WorkOrder 프로세스 재시작. ADMIN/TECHNICIAN/USER 각각 권한에 맞는 목록, 상세, 이력, 예약 조회를 확인하고 다른 조직 및 단지의 회원과 자원 정보가 반환되지 않는지 확인한다.

3-7 패치 작성 환경에서 REST 클라이언트 17개 및 자원 이름 보강 5개 mock 테스트와 Python 문법 검사는 통과. Java 실행 및 실제 gRPC/MCP 전체 회귀 테스트는 로컬 통합 환경에서 수행해야 한다.
