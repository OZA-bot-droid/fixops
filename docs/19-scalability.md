# 성능·확장성 검토

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

Member 집중 의존성은 인증/권한/세대/알림 도메인의 영향이다. K8s만으로 DB 병목 또는 동기 호출 fan-out을 제거할 수 없다. 우선 API별 RPS·p95/p99·실패율, DB pool·쿼리, Redis latency, RabbitMQ backlog, batch 처리량을 계측한다. 인가 캐시는 권한 회수와 일관성 검증 전 적용하지 않는다.

향후 수평 확장: 무상태 인스턴스, 공유 Redis/DB, Consumer 중복 처리 보장, readiness/liveness, 제한된 retry 및 timeout, 배치 워커 동시성. K8s/EKS는 운영 이행 계획으로 분리하고 실제 manifest/부하 시험 전 완료 선언 금지.
