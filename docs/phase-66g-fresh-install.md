# Phase 6.6g — 현재 정책 및 신규 설치

기준: 2b530478e7d6aebc1ac468e3f2b13c07bba2f095. Phase 6.6f CI success. 기존 설계 문서는 역사적 기록이며 아래 변경사항이 충돌하는 범위에서 우선한다.

## 폐기 및 유지

폐기: 개인 입주민 등록/심사/등록 코드/직접 등록 API 및 테이블, 기존 연결을 통한 권한 획득, 세대 인증 기능 플래그, 명부 퇴거 expectedConnectionId/connection_id/linked 필드, 생성 legacyBlocked 필드.

유지: 공통 이메일·휴대전화 인증, 비밀번호 재설정, 이메일 찾기, 명부 등록·업로드·퇴거, 세대 계정·입주 버전·활성화 코드, 개인 관리자/기술자/공장 사용자, Redis 및 JWT 검증, 허용 API 목록. `/resident-enrollments`에 대한 명시적 denyAll은 의도된 보호이며 삭제하지 않는다. `/resident-units/mine`은 세대 위치 조회 계약으로 유지한다. 세대 AI/MCP 접근 확대 없음.

명부와 계정은 아직 자동 연결되지 않는다. 명부 등록은 본인인증 또는 거주 확인이 아니다. Phase 6.7에서 선택적 대표자 연결을 구현한다.

## 전체 초기화 (개발/시연 전 승인된 환경만)

모든 팀원이 기존 DB를 더 이상 사용하지 않는지 확인하고, 필요한 데이터는 먼저 백업한다. 실제 실행 중인 Compose 프로젝트가 대상인지 `docker compose ls`, `docker compose ps -a`로 확인한다. 외부 볼륨/외부 DB/bind mount는 삭제되지 않는다. `.env`, JWT 키는 유지한다. `.env`의 폐기된 세대 인증 플래그 한 줄만 제거한다. 다른 비밀값을 초기화하지 않는다.

```powershell
docker compose config --quiet
# 데이터 영구 삭제: 승인된 개발 프로젝트에만 실행
# messaging profile 볼륨까지 포함
docker compose --profile messaging down -v --remove-orphans
# 메시징 비활성 환경
docker compose up -d --build
# 메시징 활성 환경에서는 위 명령 대신:
# docker compose --profile messaging up -d --build
docker compose ps -a
docker compose logs --tail=200 member asset workorder inventory ai-migrate
```

messaging profile 사용 시 RabbitMQ 비밀번호와 messaging/consumer 설정을 먼저 확인한다. Member DB V1~V26은 재정렬된 이력이므로 기존 Flyway history에 repair를 사용해 억지로 맞추지 않는다. 운영 DB에서는 별도 마이그레이션 전략이 필요하다.

## 검증

```powershell
python scripts/check_member_fresh_schema.py --static-only
python scripts/check_member_fresh_schema.py
```

두 번째 명령은 독립 컨테이너 SQL 검증이다. 실제 Compose 구동 후 Flyway와 Hibernate, ai-migrate 종료 코드, 관리자 초기 로그인, 조직 승인, 단지 등록, 명부 없이 세대 계정 생성/활성화, 새로고침, 신고 및 알림, 초기화 후 기존 세션 차단을 확인한다. CI 통과만으로 이 통합 검증을 완료했다고 판단하지 않는다.

## Phase 6.7 준비

명부 선택적 연결을 입주 버전 단위로 설계한다. 활성 명부 0건은 수동 입력/건너뛰기, 1건은 자동 후보, 다수는 관리자가 대표자를 선택한다. 서버가 조직·단지·세대 및 활성 명부 상태를 재검증한다. 명부 정보로 email_verified 또는 연락처 인증을 자동 설정하지 않는다. 개인정보 암호화·마스킹·감사 이력, 퇴거 시 접근 차단을 후속 단계에서 구현한다.

## 검증 범위

6.6g는 문서 및 정적 회귀 방지 정리다. 운영 코드 전체 감사, 실제 PostgreSQL/Flyway 및 Docker 통합 검증은 별도 수행한다.
