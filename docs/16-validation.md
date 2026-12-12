# 통합 검증 및 결과 기록

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

본 개정에서 확인한 것은 저장소 정적 파일 및 과거 제공 실행 결과다. 현재 HEAD CI 성공, 실제 Docker 실행, AWS 배포는 직접 검증하지 않았다.

| 항목 | 상태 | 완료 근거 |
|---|---|---|
| 세대 배치 | IMPLEMENTED (DDL/controller 확인) | 1,000건·중복·취소·재시도 E2E 필요 |
| 위임 관리자 | DISABLED_BY_DEFAULT | 활성화/회수/세션/교차 인가 필요 |
| V4 알림 | 일부 이전 실행 관찰 | 모든 이벤트 및 수신 역할 확인 |
| AI Booking | 문서/Proto/인가 API 확인 | 실제 Java–Python–Member E2E |
| CI | 워크플로우 존재 확인 | 정확한 커밋의 Actions 결과 |
| AWS | 계획 | HTTPS·DB·기능·철수 검증 |

검증 기록 형식: 날짜 / commit / 환경 / 기능 / 명령 / 예상 / 실제 / 증빙 링크 / 담당 / 판정. 실패 시 원인 및 재검증 결과를 함께 기록. CI 통과는 실제 운영 완료와 구별한다.

필수 게이트: clean install, DB migration, 인증·세대·권한, cross-tenant deny, 업무 동시성, RabbitMQ 중복/DLQ, AI 이력 권한 회수, 브라우저 E2E, AWS smoke, backup/restore.
