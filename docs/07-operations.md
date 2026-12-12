# 배포·운영·CI/CD

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

현행 Compose 구성: postgres, redis, rabbitmq, member, asset, workorder, inventory, ai-migrate, ai, mcp, gateway, frontend. 최신 compose에는 messaging profile 선언이 확인되지 않으며 Integration CI가 RabbitMQ를 명시적으로 기동한다. 이전 Phase의 profile 명령을 무조건 적용하지 않는다. frontend 호스트 127.0.0.1:8088. ai는 ai-migrate 성공 후 시작한다.

```powershell
python scripts/dev.py init
# 기존 .env가 있다면 재생성하지 말고 누락 변수만 검토
 docker compose config --quiet
 docker compose build
 docker compose up -d --wait postgres redis rabbitmq
 docker compose up -d --wait
 docker compose ps -a
 docker compose logs --tail=200 member asset workorder inventory ai-migrate
```

RabbitMQ 비밀번호 32자 이상, guest 금지; Redis 비밀번호 필수. 공용 DB는 PostgreSQL만 공유하고 DB 접근을 팀원 IP로 제한한다. 개발자 비밀값은 별도 보관. Docker DNS와 호스트 IP를 혼동하지 않는다. 기존 볼륨은 백업 없이 삭제하지 않는다.

CI: fixops-ci는 계약 검사, Java 5개 서비스 clean test bootJar, frontend npm ci/Node 테스트/build 등을 정의. fixops-integration은 이미지 빌드, 인프라 health, ai-migrate exit=0, vector 확인 및 내부 HTTP 검증을 정의. main/release 대상 strict 설정. Security/Release/Discord workflow는 존재 확인, 상세 성공 여부는 Actions에서 확인한다.

AWS 후보: 서울 리전, EC2 Compose, RDS PostgreSQL, ALB/ACM, private DB/브로커, 예산 $400. 이는 계획이며 실제 배포 여부·리소스·비용은 미확인. 현재 loopback 바인딩 그대로는 외부 ALB 접근 불가하므로 승인된 배포 설정에서 Nginx 진입점만 ALB SG로 허용한다. 운영 TLS·비밀 관리·백업·복구 테스트·철수 계획을 확인한다.
