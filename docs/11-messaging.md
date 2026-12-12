# RabbitMQ 이벤트 및 알림 계약

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

RabbitMQ 4.2.9-management / fixops vhost. `fixops.events` topic exchange 및 `member.notification.queue` 기반 전달. Retry/DLQ 및 Outbox를 통해 원본 업무 커밋과 메시지 전달을 분리한다.

```mermaid
flowchart LR
 D[업무 DB] --> O[Outbox]
 O --> B[Exchange]
 B --> Q[Member Queue]
 Q --> C[Consumer]
 C --> N[Member 알림 저장]
 N --> F[읽음/Toast]
 C -. 실패 .-> R[Retry]
 R --> Q
 R -. 소진 .-> L[DLQ]
```

V34–39 Member V4 메타데이터·receipt·후보 가시성·Asset/Inventory/개인 Booking admission. Asset V11, Inventory V10, WorkOrder V31 Outbox. 이전 실행에서 관찰된 ASSET_REGISTERED, INVENTORY_REQUESTED, BOOKING_CONFIRMED는 일부 기능 검증 근거이며 전체 역할/이벤트 검증은 아니다. 업무 이벤트와 수신자 권한·입주 차수·조직·단지 스코프를 보존한다. V35 계약은 stable UUID와 의미 fingerprint 중복/충돌 보호를 설명한다. 정확한 routing key, retry TTL 및 max attempts는 코드와 실제 broker topology 조회 결과로 확정한다.

장애 테스트: 발행 실패, confirm/return, 중복 전달, UUID 충돌, 권한 변경, ACK 전 DB rollback, retry/DLQ, 재시작 후 재발행, Toast 중복 방지. 운영에서 브로커 관리 UI를 외부 공개하지 않는다.
