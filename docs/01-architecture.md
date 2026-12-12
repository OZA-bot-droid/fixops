# 통합 시스템 설계 v2.0

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

FixOps는 공동주택 및 공장 시설 유지보수 MSA다. 신고·작업·예약·설비·재고 및 AI 점검을 하나의 UI로 제공한다.

```mermaid
flowchart TB
 U[React / Nginx :8088] --> G[Gateway :8080]
 G --> M[Member :8081] & A[Asset :8082] & W[WorkOrder :8083] & I[Inventory :8084] & AI[AI :8085]
 M --> MD[(member_db)]
 A --> AD[(asset_db)]
 W --> WD[(workorder_db)]
 I --> ID[(inventory_db)]
 AI --> AID[(ai_db / vector)]
 G --> R[(Redis)]
 M --> R
 A --> Q[RabbitMQ]
 W --> Q
 I --> Q
 Q --> M
 AI --> MCP[MCP :8090]
 MCP --> A & I & W
 MCP -. gRPC :9093 .-> W
 A -. 인가 .-> M
 W -. 인가 .-> M
 I -. 인가 .-> M
 AI -. 인가 .-> M
```

| 구성 | 책임 |
|---|---|
| Gateway | 인증 경계·라우팅·외부 신원 헤더 보호 |
| Member | 신원·조직·단지·권한·세대·알림 |
| Asset | 위치 계층, 설비, 카테고리, 건축물대장 |
| WorkOrder | 신고, 배정, 작업, 방문 예약 |
| Inventory | 부품, 재고, 요청, 원장 |
| AI/MCP | RAG, 대화 및 권한 제한 업무 조회 |

기술 기준: Member Gradle에서 Java 21 / Spring Boot 4.0.9 확인. 프론트 Node >=22.12 <23, React 19, Vite 7, Tailwind 4.1, Axios 1.7 (package.json 선언 범위, 실제 lock 버전 별도). Compose는 PostgreSQL 16/pgvector 0.8.2, Redis 7.4, RabbitMQ 4.2.9-management를 선언한다. Python 패키지 정확한 버전은 각 pyproject/lock을 참조한다.

DB는 논리적으로 서비스별 분리하며 다른 DB에 직접 FK를 두지 않는다. Member 장애는 로그인·세션 및 인가 의존 업무에 영향을 줄 수 있다. 권한 확인 실패 시 허용하지 않는다. K8s/EKS, HA는 별도 후속 설계이며 현행 운영 사실이 아니다.

근거: [Compose](https://github.com/OZA-bot-droid/fixops/blob/develop/compose.yml), [프론트 패키지](https://github.com/OZA-bot-droid/fixops/blob/develop/frontend/package.json).
