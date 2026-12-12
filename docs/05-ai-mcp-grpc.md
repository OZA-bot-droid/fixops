# AI·MCP·gRPC·RAG 계약

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

AI는 업무 조회 및 추천을 수행하며 실제 업무 변경은 승인된 업무 서비스 경로에서 처리한다. AI/MCP Tool 허용 목록과 Proto 전체 RPC 선언은 동일하지 않다.

```mermaid
sequenceDiagram
 participant U as User
 participant A as AI
 participant M as MCP
 participant W as WorkOrder
 participant P as Member
 U->>A: 상담 요청
 A->>W: 사전 리소스 인가
 W->>P: 업무 권한 확인
 A->>M: 위임된 조회
 M->>W: REST 또는 gRPC
 W-->>M: 결과
 M-->>A: 제한된 결과
 A->>W: 재검증
 A-->>U: 허용된 응답
```

실제 schedule.proto 선언: ScheduleQueryService 9개 RPC (GetAvailableSlots, ListSchedules, ListMySchedules, ListRequestedSchedules, GetSchedule, GetWorkOrderSchedules, GetReportBookingContext, GetReportBookingHistory, GetClosedDays), ScheduleCommandService 2개 (CreateSchedule, CancelSchedule). 선언은 실행 가능 또는 AI 허용을 의미하지 않는다. 실제 AI booking 문서는 read-only get_available_slots만 허용하며 BOOKING_TOOLS_ENABLED, MCP_TOOLS_ENABLED, WORKORDER_GRPC_ENABLED 의존성을 명시한다.

AvailabilityRequest: date=2, work_order_id=4, 필드 1/3 및 asset_id/duration_minutes 예약 처리. 응답에는 work_order_id, date, time_zone, duration_minutes, slot_interval_minutes, unavailable_reason 포함. 기존 단일 RPC 예시는 폐기. 담당자 ID는 예약 필드 처리. 슬롯 ID는 실제 예약 ID가 아니다.

AI/MCP 인가: Asset/Inventory/WorkOrder/Booking별 조회 권한, 비공개 이력 마커, 대화 저장·최근 이력·누적 요약·Replay·SSE 전달 시 재검증. 권한 오류에서 우회 fallback 금지. RAG 문서 읽기/쓰기 권한은 독립적으로 검증. 프론트 AI는 ADMIN/TECHNICIAN 및 AI 권한으로 제한되며 세대 UI에는 현재 직접 AI 라우트가 없다. 운영 TLS와 실제 Java/Python/Member 통합은 미검증.

근거: [Proto](https://github.com/OZA-bot-droid/fixops/blob/develop/contracts/proto/fixops/schedule/v1/schedule.proto), [Booking Tool](https://github.com/OZA-bot-droid/fixops/blob/develop/docs/phase-675f-6-5e-3c-booking-tool.md), [AI UI closure](https://github.com/OZA-bot-droid/fixops/blob/develop/docs/phase-675f-6-6-7-ai-ui-closure.md).
