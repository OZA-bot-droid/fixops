# Phase 6.7.5b — ADMIN 초대 및 수락 준비

기준 커밋 `1c6d34fc806d8ec27430cb2f6393725cc962ba19` (feature/single-org-onboarding). V28의 활성 ADMIN guard는 수정하지 않는다. V29는 기존 invitations에 ADMIN 역할, revoked_at, 중복방지 인덱스, 상태 View를 추가한다. 관리자 수락은 조직 소속 및 권한 부여가 아니다.

## API (Gateway prefix /api)
- POST /organizations/{id}/invitations: 기존 {email, role} 중 role=ADMIN 허용. 활성 OWNER만 가능. 초대 대상은 가입 전 이메일도 가능, 실제 수락 시 개인 계정·인증 이메일 확인. 24시간, 랜덤 32바이트 URL-safe 토큰, DB SHA-256 해시. 응답 data: id, token, expiresIn=86400, role=ADMIN, status=INVITED, emailSubmitted. 토큰은 기존 초대 방식과 동일하게 대표 관리자에게 최초 발급 시에만 반환. SMTP 제출 여부이지 실제 수신 확인이 아니다. 설정되지 않았거나 전송 실패 시 false, 발급은 유지하고 대표가 안전한 별도 경로로 전달할 수 있다. 원문 토큰은 DB/감사 로그/URL에 저장하지 않는다.
- POST /invitations/accept: {token}. 본인의 인증된 이메일, OWNER의 현재 권한, 토큰 만료·취소·사용 여부, 활성 조직/대기 조직 신청 없음 검증. 응답 {organizationId, role: ADMIN, status: PENDING_ACTIVATION}. organization_members, member_complex_access, JWT, Redis 세션을 변경하지 않는다. 기존 직원/기술자 가입 동작 유지.
- GET /organizations/{id}/admin-invitations?page=0&size=20: OWNER만, 해당 조직 목록. 토큰/해시 제외.
- PATCH /organizations/{id}/admin-invitations/{invitation}/revoke: OWNER만, INVITED 또는 PENDING_ACTIVATION 취소. 취소 후 토큰 재사용 불가. 만료된 미수락 초대는 재발급 시 폐기.

상태: INVITED / EXPIRED / PENDING_ACTIVATION / REVOKED. 수락 후의 24시간은 활성화 대기 만료 시간이 아니다. 대표가 대기 취소 가능. 동일 조직/이메일에 열려 있는 ADMIN 초대는 하나, 수락한 대기 ADMIN 초대는 회원당 하나. 초대 수락은 활성 소속을 선점하지 않는다. 이후 직원 초대 수락 등으로 소속이 변경될 수 있으므로 최종 활성화 시 단일 활성 조직/이메일/초대자/권한 범위를 재검증해야 한다. 활성화 단계에서 인덱스 및 View 상태 전이를 확장한다.

SMTP: 기존 VERIFICATION_EMAIL_PROVIDER=smtp, MAIL_FROM 및 MAIL_* 설정 사용. 실제 전송은 트랜잭션 커밋 후 동기 호출, 실패 시 emailSubmitted=false. 별도 메일 재전송·outbox는 미구현. 로그에는 실패 예외 클래스명만 기록. 새로운 환경변수 없음. 대표가 초대할 UI 및 목록/취소 UI는 6.7.5i, 현재 API로만 발급. 기존 OrganizationJoinPage는 관리자 수락 대기 메시지를 표시하고 강제 로그아웃하지 않는다. Redis rate limit 발급/취소 10회/60초, 기존 수락 API도 30회/60초 적용. no-store.

6.7.5c 담당 단지, d 업무 권한, e~g 서버 인가, h 권한 보호/이전, i~k UI/통계, l 세션/감사, m 통합 검증 완료 전 활성화 금지. 기존 역할 승격 차단 유지. 관리자별 통계 등 전 항목 필수. 별도 관리자 JWT claim을 이번 단계에서 만들지 않는다.

검증: V29 SQL fixture, JUnit 서비스/Controller 9개 작성. 실제 Gradle·JUnit·PostgreSQL·SMTP·브라우저 검증은 미실행. 원격 CI로 확인. 개발 DB 초기화나 GitHub 직접 변경 없음.
