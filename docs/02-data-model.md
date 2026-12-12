# ERD 및 데이터 소유권

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

| 서비스 | 확인된 마이그레이션 범위 | 핵심 변화 |
|---|---|---|
| Member | V1–V40 | V19 단일 조직, V20–26 세대/알림, V27 거주 프로필, V28–33 관리자, V34–39 V4 알림, V40 배치 |
| Asset | V1–V11 | 위치·설비·카테고리·상태·코드 시퀀스·V11 Outbox |
| WorkOrder | V1–V31 | 신고/작업/예약/제안/이력·입주 스코프·감사·사진·V31 예약 Outbox |
| Inventory | V1–V10 | 부품/재고/요청/이미지/원장·V10 Outbox |
| AI | Alembic | 대화·요약·RAG ACL·입주 스코프·이력 의존성·생성 멱등성 |

```mermaid
erDiagram
 ORGANIZATIONS ||--o{ HOUSEHOLD_ACCOUNT_BATCH_JOBS : owns
 APARTMENT_COMPLEXES ||--o{ HOUSEHOLD_ACCOUNT_BATCH_JOBS : scopes
 MEMBERS ||--o{ HOUSEHOLD_ACCOUNT_BATCH_JOBS : requests
 HOUSEHOLD_ACCOUNT_BATCH_JOBS ||--o{ HOUSEHOLD_ACCOUNT_BATCH_ITEMS : contains
```

V40 물리 계약: jobs.id UUID PK, organization_id/complex_id/requested_by FK, request_key UUID, status, created_at, completed_at. 조직·단지·요청자·request_key 유일. 조직·단지당 PENDING/RUNNING 작업 1개를 부분 유일 인덱스로 강제. items는 (job_id, location_id) 복합 PK, job_id 삭제 CASCADE, building_no/unit_no, status, attempt_count, error_code, next_attempt_at. location_id는 외부 Asset 위치 논리 참조.

기존 Member V1–26 재정렬 이력이 있으므로 이미 적용된 운영 DB에 repair로 강제 적용하지 않는다. 신규 스키마는 승인된 별도 DB에서 검증. 물리 전체 ERD는 실제 마이그레이션 실행 후 pg_dump --schema-only 또는 DB 메타데이터로 생성한다. 본 문서는 확인된 범위의 논리 계약이며 전체 컬럼 사전은 아니다.
