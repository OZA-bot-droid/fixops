# Member Service

Java 21 / Spring Boot 4.0.9 / PostgreSQL 16 / Flyway / JPA. 내부 포트 8081. 직접 외부 공개하지 않고 Gateway를 통해 접근한다.

## 현재 정책 (Phase 6.6)

- PERSONAL: 이메일 기반 계정. 공동주택 ADMIN·TECHNICIAN, 공장 ADMIN·TECHNICIAN·USER.
- HOUSEHOLD: 공동주택 세대별 고정 로그인 ID, 활성화 코드, 입주 버전. 개인 이메일 인증과 별개이며 활성 입주만 로그인할 수 있다.
- PLATFORM_ADMIN은 플랫폼 전역 권한으로 별도 관리한다.
- 명부는 선택적이며 등록·업로드·퇴거 자체가 계정 인증이나 권한을 부여하지 않는다.
- JWT/HttpOnly Cookie/Redis 및 DB의 현재 입주 버전 검증을 유지한다. 세대 계정은 허용 경로만 접근한다.
- 명부 개인정보 자동 연결은 Phase 6.7 이후 구현 범위이며 완료된 기능이 아니다.

Member DB는 현재 V1~V26 신규 설치 기준이다. 기존 스키마를 그대로 재사용하지 않는다. 초기화와 검증 절차는 [최신 안내](../docs/phase-66g-fresh-install.md) 참조.

`./gradlew clean test bootJar --no-daemon` (Windows: `gradlew.bat`). 실제 DB 검증은 별도 스크립트 및 통합 기동으로 수행한다.
