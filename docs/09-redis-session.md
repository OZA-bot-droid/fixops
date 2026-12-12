# Redis 세션 관리

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

JWT 서명 검증과 활성 Redis SID를 결합한다. Member는 세션 발급·회수, Gateway는 활성 세션 확인을 담당한다. 입주 차수, 조직 소속, 권한 회수, 로그아웃은 세션 유효성에 영향을 준다. Redis 장애 시 인증 검증을 우회하지 않는다. V16 세션 장치 메타데이터, V17 정합성 복구 감사, V22 입주 스코프를 반영한다.

Redis 7.4-alpine, AOF 및 noeviction, 비밀번호 필수, 기본 loopback 바인딩. AUTH_CONSISTENCY 검사와 REPAIR는 기본 false. 복구를 무조건 활성화하지 않고 읽기 점검과 승인된 복구를 구분한다. DB/Redis 불일치, 세션 회수 후 기존 Access/Refresh, 다중 브라우저, 장애/재기동 테스트를 기록한다.
