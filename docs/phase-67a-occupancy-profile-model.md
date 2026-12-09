# Phase 6.7a — 입주 버전별 개인정보 모델

기준: `1ef8af5783da70d7240ebb88ee7997957d35e446`, `feature/single-org-onboarding`.

## 결정

- V1~V26 유지, V27 신규 추가. 기존 계정이나 명부에 자동 백필하지 않는다.
- 고정 세대 로그인 ID 및 `members.display_name`의 세대 라벨 유지. 개인정보와 인증 상태는 분리한다.
- `household_occupancy_profiles`는 `(member_id, occupancy_version)` PK/FK로 입주 기간당 최대 하나의 대표 프로필 스냅샷을 저장한다. 공실 계정에는 프로필을 만들지 않는다. 프로필 미등록은 행 없음(NONE)으로 표현한다.
- `ROSTER`는 활성 명부 행 ID 및 성명·연락처 암호문을 요구한다. `MANUAL`은 명부 링크 없이 성명 또는 연락처 암호문을 허용한다. 암호문만 저장하며 평문 및 연락처 검색용 HMAC은 추가하지 않는다.
- 조직/단지/동/호수 일치 필수. XLSX 명부의 location_id가 NULL이면 동·호수 일치로 후보가 될 수 있으며, 값이 있으면 세대 location_id와도 일치해야 한다. 이후 API는 Asset의 현재 UNIT 존재 여부를 별도로 검증한다.
- 명부 수정 시 스냅샷을 자동 변경하지 않는다. 명부 퇴거도 즉시 세대 세션을 회수하지 않는다. 후속 6.9에서 운영자 확인 정책을 구현한다.
- 입주 종료(ended_at 설정) 시 동일 트랜잭션에서 해당 프로필 행 삭제. 비개인정보 입주 이력 및 원본 명부는 유지한다. 백업/로그 보존 및 실제 개인정보 파기 정책은 별도 운영 설계 대상이다.
- DB Trigger는 현재 열린 입주 및 명부 범위를 검사하고 키 변경을 차단한다. 암호화 진위·관리자 권한·업무 정책을 대체하지 않는다. DB 쓰기 권한은 Member Service에 한정한다.

## 관계

```mermaid
erDiagram
  MEMBERS ||--o| HOUSEHOLD_ACCOUNTS : owns
  HOUSEHOLD_ACCOUNTS ||--o{ HOUSEHOLD_OCCUPANCIES : history
  HOUSEHOLD_OCCUPANCIES ||--o| HOUSEHOLD_OCCUPANCY_PROFILES : optional_snapshot
  RESIDENT_ROSTERS ||--o{ ROSTER_ENTRIES : contains
  ROSTER_ENTRIES o|--o{ HOUSEHOLD_OCCUPANCY_PROFILES : source
```

## 후속 구현 계약

1. 6.7b: 기존 `HouseholdAccountService.scope`와 동일한 관리자 범위 및 조직→단지 잠금, 대상 세대 확인. 명부 후보는 활성 로스터/행 및 동·호수/위치 일치. 후보 수 0/1/N, 최소한의 마스킹된 정보 반환. 읽기 API는 캐시 금지.
2. 6.7c: 0건은 직접 입력/건너뛰기, 1건 자동 선택, 복수는 대표 선택. 명부 버전/선택 행 ID를 서버에 전달하되 서버에서 재검증한다.
3. 6.7d: 기존 issue의 VACANT→PENDING_ACTIVATION 및 occupancy 생성 후, 동일 트랜잭션에 프로필을 등록한다. 재발급은 기존 프로필을 자동 덮어쓰지 않는다. 관리자 승인·입주 확인에 따른 발급 제한은 6.8에서 처리한다.
4. 6.7e/f: 직접 입력과 나중 명부 연결은 현재 입주 버전만 수정한다. 명부 출처 변경 시 명시적인 관리자 확인과 감사 로그 필요.
5. 암호화는 첫 실제 개인정보 저장 API 이전에 구현한다. AES-GCM 무작위 IV, 별도 용도 키/도메인 분리, AAD에 member_id·occupancy_version·필드명 포함. 기존 RosterCrypto의 roster ID AAD 암호문을 그대로 복사하지 않는다. 원본 명부를 안전하게 복호화 후 새 컨텍스트로 재암호화한다. 오류/로그/응답에 평문 노출 금지. 암호화 키 관리·테스트는 6.7g에서 보강한다.
6. 명부 일치 또는 프로필 존재만으로 본인인증, 이메일/SMS 인증, 입주 승인 완료로 판단하지 않는다. 6.8에서 입주 확인과 연락처 인증 상태를 별도 구현한다.

## 적용 범위 및 검증

V27과 기존 disposable PostgreSQL 검증 SQL만 변경. 기존 로그인/계정 발급 API, Java 및 프론트엔드 변경 없음. 검증 SQL의 가짜 암호문은 제약조건 테스트 전용이며 실제 암호화 검증이 아니다. 실제 PostgreSQL/Flyway 실행은 미수행. 기존 CI는 정적 검사만 수행하며 DB 동작 검증은 `python scripts/check_member_fresh_schema.py`로 별도 실행한다.
