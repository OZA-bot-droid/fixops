# HttpOnly Cookie 및 인증 개선

> 기준: 2026-12-12 / develop 트리 SHA `47e132642a76b4da11290fef66a226a2a1d36e15` / 시연 2026-12-21. 정적 확인과 실제 통합 검증을 구분한다.

기존 v1.1의 로그인/refresh/logout, Cookie 회전 및 Origin/CSRF 정책을 보안 기준으로 유지한다. 실제 Cookie 속성(Secure, SameSite, Path, Max-Age), CORS allowlist와 토큰 저장 방식은 배포 환경별 응답 헤더로 재검증한다. 기존 정책 문서만으로 적용 완료로 판정하지 않는다.

회귀 항목: 로그인·새로고침·새 탭·로그아웃·로그아웃 실패·서버 연결 실패·다른 SID·만료·회수·퇴거·권한 변경·Cross Origin 요청. 현재 App.jsx는 인증 복구 실패와 로그아웃 실패를 분리 표시하고 재시도 및 브라우저 인증 초기화를 제공한다.
