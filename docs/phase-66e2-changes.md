# Phase 6.6e-2 — 신규 설치용 Member Flyway 정리

기준: `103a9f4b7cafcc529db497521f43f6c95d6c05d2` / `feature/single-org-onboarding`.

기존 데이터를 보존하지 않는 신규 설치만 지원한다. V29 추가 없이 V4, V5, V6, V14, V15, V20, V25를 교체하고 V9, V19를 삭제한다. 번호 공백은 유지한다. V6 파일명은 기존 경로 유지 목적이다.

- V4: 단지 권한은 ADMIN/TECHNICIAN. 세대 권한은 household_accounts와 활성 household_occupancies로 확인한다.
- V5: 명부 네 테이블 유지, resident_units 및 전용 인덱스 제거.
- V6: verification_challenges 유지, resident_enrollments 제거. V14/V15는 개인 이메일, 비밀번호 재설정, 휴대전화 인증 목적만 허용. 이메일 찾기는 V16의 독립 테이블을 사용한다.
- V9/V19: 개인 입주민 등록 코드/시도 및 직접 신청 테이블 생성 제거.
- V20/V25: 개인 알림은 공장 또는 공동주택의 관리자/기술자만 허용. 기존 명부/개인 세대 연결 참조 제거. V20 시점에는 account_type이 없으므로 참조하지 않는다. V25의 세대 알림 UNION 및 트리거와 V27/V28은 유지한다.

검증: 원격 28개 마이그레이션의 관련 참조를 검토했다. PostgreSQL 실제 실행 및 Flyway validate, 전체 CI는 미실행. 초기화 전 모든 서비스 정지, 필요한 데이터 백업 및 외부 DB/볼륨 확인 필수. 기존 DB에서 repair로 체크섬만 바꾸지 않는다.
