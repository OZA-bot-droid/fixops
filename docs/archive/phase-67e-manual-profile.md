# Phase 6.7e — 명부 없는 세대 직접 입력
기준 51d2e3c4e6318c2fa1d788b56250e074207d0643. V27 유지. MANUAL은 활성 후보가 없는 경우만 허용한다. 성명/연락처 중 하나 이상, 성명 100자 이하 및 제어문자 금지, 연락처 기존 RosterCrypto.normalize 적용. 기존 조직→단지→회원→세대 잠금과 MANDATORY 프로필 저장 트랜잭션 재사용. 서버에서 후보 존재를 재검증하고 409 반환. NONE/ROSTER 및 재발급에는 직접 입력 필드 금지. DTO toString은 개인정보를 출력하지 않는다. 감사 로그에 평문 저장하지 않는다. 요청 본문 로깅은 운영에서 금지해야 한다. 프로필 삭제는 V27 기존 trigger 사용. 명부 연동/본인인증/입주 확인 상태는 변경하지 않는다.

POST 기존 activation-code 경로: expectedOccupancyVersion, expectedOccupancyStatus=VACANT, profileSource=MANUAL, manualName, manualContact. rosterVersion/rosterEntryId는 보내지 않는다. 직접 입력은 현재 입주 프로필에만 저장하며 원본 명부를 만들지 않는다. 프론트는 명부 조회 NONE인 경우만 직접 입력 표시. 조회 오류 시 발급 차단. 직접 입력 후 명부가 추가되면 재조회 필요. 재발급은 기존 프로필 유지. 신규 DB 실행/Gradle/JUnit/Vite 통합은 별도 검증 필요.
