# Phase 6.7.5d — 세부 업무 권한 모델
기준: d4d64b90b70fe55e234fc4a56ac8327543e96372. V31 신규 기능 마이그레이션. V28 활성화 차단 및 기존 ADMIN Role 유지. 조직당 대표 관리자만 설정 가능. 기존 데이터 초기화 방침 및 Phase 7 취소 유지.

## 모델
- 36개 개별 권한, 10개 프리셋. AI 대화와 문서 관리를 분리하고 부품 요청 등록(PART_REQUEST_WRITE)을 추가했다. 기존 제안의 35개보다 하나 증가.
- 프리셋은 저장 시 개별 코드로 확장한다. 프리셋 변경이 기존 제안에 자동 전파되지 않는다. 암묵적 READ/WRITE 포함 관계 없음.
- BUILDING: 입주/세대/시설/작업/예약/AI 대화/통계는 단지별; 재고/구성원/AI 문서는 조직 공통. FACTORY: 조직 공통만, 입주/세대 제외. 재고의 PartController/StockController/StockQueryController/PartRequestController는 현재 organizationId 기준 데이터 처리이므로 단지 격리를 과장하지 않는다. AI 문서 범위 및 기타 리소스 범위는 6.7.5e~g에서 실제 쿼리 기준으로 재확인; 불일치 시 기본 거부하고 모델 조정한다.
- NULL complex_id는 조직 전체 범위의 명시적 권한이지 단지 wildcard가 아니다. 대표 권한(ADMIN 초대/삭제/이전/권한 변경)은 카탈로그에 없다. TECHNICIAN_MANAGE는 TECHNICIAN만 대상이며 다른 ADMIN/USER 승격 및 해제는 금지하는 후속 인가 계약.
- 준비 권한은 admin_invitation_permissions에만 기록. organization_member_permissions는 현재 INSERT/UPDATE를 DB에서 금지. V28의 신규 활성 ADMIN 차단도 유지. 이후 실제 활성화 시점에 DB gate와 서비스 인가를 함께 해제해야 한다.
- 범위 변경에서 유지되는 단지의 준비 권한은 보존, 제거되는 단지의 권한은 FK CASCADE 삭제. 조직 공통 권한은 그대로 유지. 초대 취소 시 준비 데이터는 이력으로 남지만 더 이상 수정할 수 없다. 만료·관리권 종료 후에는 실제 활성화 금지.
- 준비 권한 설정은 현재 초대 발급과 별도 API이며 빈 선택은 전체 권한 없음. 최종 활성화는 최소 유효 업무 권한 및 scope/권한/이메일/초대자/조직 소속 재검증 필요.

## API (Gateway /api prefix)
GET /organizations/{org}/admin-permission-catalog: organizationKind, permissions (code/display_name/building_scope/factory_allowed), bundles, bundleItems. 전체 카탈로그를 반환하므로 UI는 kind/scope 필터 적용.
GET /organizations/{org}/admin-invitations/{invitation}/permissions: id, scopeVersion, complexIds, permissions [{complexId:null 또는 문자열, code}]. 현재 유효한 초대만 조회. 데이터는 준비 권한.
PATCH 동일 경로: 전체 교체. 예시:
```json
{"expectedScopeVersion":"0","selections":[{"complexId":"10","permissionCodes":["ASSET_READ"],"bundleCodes":["WORK"]},{"complexId":null,"permissionCodes":["STOCK_READ"],"bundleCodes":[]}]}
```
각 selection에는 두 배열 필수(빈 배열 가능). 동일 범위 중복, 미지 코드, 허용되지 않은 권한, 미지정 단지 거부. factory는 complexId:null만. 단지별 권한과 조직 공통 권한을 하나의 selection에 혼합하지 않는다. 동일 권한이 bundle과 명시 목록 양쪽에 있으면 한 번만 저장. scope_version은 담당 단지 변경과 권한 변경 모두에서 증가. 조직 잠금 → 초대 잠금 → 단지 ID 오름차순 잠금. 이전 버전 요청 409. 범위/권한을 다시 읽고 수정. 감사 로그는 버전과 초대 ID만 저장. 캐시 금지. 읽기 30/60초, 변경 10/60초.

## 검증 및 다음 단계
기존 CI의 V31 SQL assertion 및 JUnit 자동 실행 대상. 신규 Java 테스트 11개. 실제 DB 및 Gradle 실행은 신규 CI에서 검증. UI는 6.7.5i/j에서 구현. 6.7.5e~g에서 실제 서버 인가, 6.7.5h 보호, 6.7.5k 통계, 6.7.5l 회수/전파, 6.7.5m 최종 검증 및 활성화 gate 정리. 권한 준비가 곧 업무 접근 허용을 뜻하지 않는다. 모든 확장 단계 필수.
