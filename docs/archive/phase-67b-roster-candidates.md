# Phase 6.7b — 세대별 활성 명부 후보 조회

기준 커밋 `1ef8af5783da70d7240ebb88ee7997957d35e446` / `feature/single-org-onboarding`.
6.7a는 기준 커밋에 없지만 본 변경은 V1~V26만 사용하며 6.7a 파일을 수정하지 않는다. 6.7d 전까지 V27 반영 필수.

## API

`GET /api/organizations/{org}/complexes/{complex}/household-accounts/{member}/roster-candidates`

관리자 개인 JWT로 호출. 기존 Gateway `/api/organizations/**` 라우팅 및 Member 보안 필터 유지. `HouseholdAccountService.scope` 재사용(조직→단지 잠금, 활성 BUILDING 관리자·활성 관리권·VERIFIED 단지·ADMIN 권한). 대상 계정과 소속도 서버에서 검사. Asset `resolve`로 현재 UNIT의 동/호수와 location_id 재검증. 로스터/행 ACTIVE, 동/호수 정확 일치, location_id NULL 또는 동일, 입주일이 미래가 아니고 퇴거일이 없는 후보만 조회. 날짜 기준은 PostgreSQL current_date. 이는 보수적인 후보 선별 정책이며 자동 입주 승인과 다르다. 100건 초과는 409(잘린 후보 목록으로 자동 선택 방지).

응답 data 예시 (가상 값):

```json
{
  "memberId": "40",
  "occupancyStatus": "VACANT",
  "occupancyVersion": "0",
  "rosterVersion": "3",
  "matchType": "SINGLE",
  "candidateCount": 1,
  "candidates": [{"rosterEntryId":"70","name":"홍길동","maskedContact":"***-****-5678"}]
}
```

ID 및 버전은 JavaScript 정밀도 손실을 피하기 위해 10진 문자열. 활성 로스터 자체가 없으면 rosterVersion=null; 활성 로스터에 후보가 없어도 버전은 반환. matchType=NONE/SINGLE/MULTIPLE. 이름은 권한 있는 관리자에게 대표 선택에 필요한 범위로만 표시. 연락처 평문/암호문/HMAC은 반환하지 않는다. 조회는 기존 로스터·계정 상태에 영향을 주지 않으며 개인정보 없는 감사 로그 한 건을 남긴다. no-store 및 관리자당 30회/60초 제한. 암호화 키 오류, 변조, HMAC 불일치 시 전체 조회 503(빈 명부로 오인하지 않음). Asset 장애도 기존 503 정책 유지.

## 후속 단계 계약

6.7c에서는 모달에서 NONE/SINGLE/MULTIPLE 상태 구분, SINGLE 자동 선택, MULTIPLE 명시 선택. 후속 발급 요청은 rosterVersion, rosterEntryId, occupancyVersion을 전달하되 서버에서 조직/단지/계정/위치/명부 버전/선택 ID/현재 상태를 재검증한다. 조회 결과는 승인·본인인증 증명이 아니며 권한 토큰이 아니다. 6.7d 전에는 API 조회만 가능하고 저장/발급에 반영되지 않는다. 명부 버전은 로스터 전체의 변경 감지 토큰이며 로스터 ID가 교체되는 경우도 후속 저장 단계에서 고려해야 한다. 현재 응답은 읽기 결과로서만 사용한다.

## 검증

기존 RosterCrypto 원본 Git blob SHA-1 `5951cf3d83c3713f3c9b2a118b2b6764cc33612b` 일치 후 마스킹 메서드 추가. Java 21 문법 검사. JUnit 19개 작성(6+10+3); 전체 컴파일·JUnit·PostgreSQL 실동작 미실행, 기존 CI 및 통합 테스트로 확인 필요. SQL 조건을 확인하는 Mockito 테스트는 실제 DB 필터링 테스트를 대체하지 않는다. 기존 명부 암호문에 대해 JDK AES-GCM 검증은 별도 격리 실행으로 확인할 수 있다. DB 초기화/직접 GitHub 수정 없음.
