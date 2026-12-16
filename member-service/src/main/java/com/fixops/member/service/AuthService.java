package com.fixops.member.service;

import com.fixops.member.model.*;
import com.fixops.member.repo.*;
import jakarta.transaction.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

@Service
public class AuthService {
    private final MemberRepository members;
    private final OrganizationMemberRepository memberships;
    private final RefreshSessionRepository sessions;
    private final AuthSessionRepository authSessions;
    private final AuthSessionCache cache;
    private final PasswordEncoder encoder;
    private final TransactionTemplate txTemplate;
    private final JwtEncoder jwtEncoder;
    private final SecureRandom random = new SecureRandom();
    @org.springframework.beans.factory.annotation.Autowired
    private HouseholdAuthorizationService householdAuthorization;
    @org.springframework.beans.factory.annotation.Autowired
    private RequestRateLimiter personalLoginLimiter;

    @Value("${fixops.jwt.issuer}")
    private String issuer;
    @Value("${fixops.jwt.audience}")
    private String audience;
    @Value("${fixops.jwt.access-minutes:15}")
    private int accessMinutes;
    @Value("${fixops.jwt.refresh-days:7}")
    private int refreshDays;

    public AuthService(MemberRepository members, OrganizationMemberRepository memberships,
                       RefreshSessionRepository sessions, AuthSessionRepository authSessions,
                       AuthSessionCache cache, PasswordEncoder encoder, JwtEncoder jwtEncoder,
                       TransactionTemplate txTemplate) {
        this.members = members;
        this.memberships = memberships;
        this.sessions = sessions;
        this.authSessions = authSessions;
        this.cache = cache;
        this.encoder = encoder;
        this.jwtEncoder = jwtEncoder;
        this.txTemplate = txTemplate;
    }

    @Transactional
    public Member signup(String email, String password, String name) {
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (members.findByEmail(normalized).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "EMAIL_ALREADY_EXISTS");
        return members.save(new Member(normalized, encoder.encode(password), name.trim(), false));
    }

    @Transactional
    public Member signup(String email,String password,String name,String rawLoginId){
        String loginId=LoginIdentifier.personalId(rawLoginId);
        if(!HouseholdLifecycleService.validPassword(password)||password.isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        String normalized=email.trim().toLowerCase(Locale.ROOT);
        if(members.findByEmail(normalized).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"EMAIL_ALREADY_EXISTS");
        if(members.findByLoginId(loginId).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"LOGIN_ID_ALREADY_EXISTS");
        Member member=new Member(normalized,encoder.encode(password),name.trim(),false);
        member.loginId=loginId;
        try{return members.saveAndFlush(member);}
        catch(org.springframework.dao.DataIntegrityViolationException ex){
            throw new ResponseStatusException(HttpStatus.CONFLICT,"ACCOUNT_IDENTIFIER_CONFLICT");
        }
    }

    @Transactional
    public Map<String,Object> registerPersonalLoginId(long memberId,String rawLoginId,String currentPassword){
        String loginId=LoginIdentifier.personalId(rawLoginId);
        Member member=members.lockById(memberId).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_CREDENTIALS"));
        requirePersonalAuthentication(member);
        if(!member.emailVerified||currentPassword==null||currentPassword.getBytes(StandardCharsets.UTF_8).length>72||!encoder.matches(currentPassword,member.passwordHash))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        if(member.loginId!=null){
            if(member.loginId.equals(loginId))return Map.of("loginId",loginId);
            throw new ResponseStatusException(HttpStatus.CONFLICT,"LOGIN_ID_ALREADY_REGISTERED");
        }
        if(members.findByLoginId(loginId).isPresent())throw new ResponseStatusException(HttpStatus.CONFLICT,"LOGIN_ID_ALREADY_EXISTS");
        member.loginId=loginId;
        try{members.saveAndFlush(member);}
        catch(org.springframework.dao.DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"LOGIN_ID_ALREADY_EXISTS");}
        return Map.of("loginId",loginId);
    }

    // Household login requires active occupancy and a dedicated session identity.
    public TokenResult loginHousehold(String loginId,String password,String userAgent) {
        return prepareHouseholdSession(loginId,password,userAgent);
    }

    private static ResponseStatusException invalidHouseholdCredentials(){
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_CREDENTIALS");
    }

    private record HouseholdCredentials(Member member, HouseholdAuthorizationService.Scope scope) {}

    // Caller must own a transaction spanning credential verification and session creation.
    // Lock member before session rows, consistent with household reset.
    private HouseholdCredentials verifyHouseholdCredentials(String loginId,String password){
        var identifier=LoginIdentifier.parse(null,loginId);
        if(!identifier.household())throw invalidHouseholdCredentials();
        if(password==null||password.isEmpty()||password.getBytes(StandardCharsets.UTF_8).length>72)
            throw invalidHouseholdCredentials();
        Member member=members.lockHouseholdByLoginId(identifier.value()).orElseThrow(AuthService::invalidHouseholdCredentials);
        if(member.isPersonal()||member.platformAdmin||member.mustChangePassword||!encoder.matches(password,member.passwordHash))
            throw invalidHouseholdCredentials();
        try{
            var scope=householdAuthorization.current(member.id);
            return new HouseholdCredentials(member,scope);
        }catch(ResponseStatusException ex){
            if(ex.getStatusCode().value()==403)throw invalidHouseholdCredentials();
            throw ex;
        }
    }

    // Create the household session and activate its Redis identity after commit.
    private TokenResult prepareHouseholdSession(String loginId,String password,String userAgent){
        UUID sid=UUID.randomUUID();
        TokenResult tokens=txTemplate.execute(status->{
            var credentials=verifyHouseholdCredentials(loginId,password);
            var member=credentials.member();
            var scope=credentials.scope();
            AuthSession session=new AuthSession(sid,member.id,Instant.now().plus(Duration.ofDays(refreshDays)));
            session.occupancyVersion=scope.occupancyVersion();
            session.deviceLabel=SessionDeviceLabel.from(userAgent);
            authSessions.saveAndFlush(session);
            return issueScoped(member,session);
        });
        Long memberId=((Number)tokens.member().get("id")).longValue();
        long version=((Number)tokens.member().get("occupancyVersion")).longValue();
        try{
            txTemplate.execute(status->{
                members.lockById(memberId).orElseThrow(AuthService::invalidHouseholdCredentials);
                AuthSession stored=authSessions.lockById(sid).orElseThrow(AuthService::invalidHouseholdCredentials);
                if(!memberId.equals(stored.memberId)||!Objects.equals(stored.occupancyVersion,version)||stored.revoked||!stored.expiresAt.isAfter(Instant.now()))
                    throw invalidHouseholdCredentials();
                householdAuthorization.requireSession(memberId,sid,version);
                cache.activateHousehold(sid,memberId,version,stored.expiresAt);
                return null;
            });
            return tokens;
        }catch(RuntimeException failure){
            try{
                txTemplate.execute(status->{
                    members.lockById(memberId).orElseThrow(AuthService::invalidHouseholdCredentials);
                    AuthSession stored=authSessions.lockById(sid).orElse(null);
                    if(stored!=null){
                        stored.revoked=true;stored.revokedAt=Instant.now();
                        sessions.revokeByAuthSessionId(sid);
                    }
                    return null;
                });
            }catch(RuntimeException ex){failure.addSuppressed(ex);}
            try{cache.revoke(sid);}catch(RuntimeException ex){failure.addSuppressed(ex);}
            if(failure instanceof ResponseStatusException rse)throw rse;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SESSION_STORE_UNAVAILABLE",failure);
        }
    }

    // Internal household refresh. Resolve the member without taking a session lock,
    // then lock member -> session, matching reset and session activation order.
    private TokenResult refreshHousehold(String raw,UUID expectedSid,Long expectedMemberId){
        if((expectedSid==null)!=(expectedMemberId==null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        String hash=sha(raw);
        TokenResult result=txTemplate.execute(status->{
            UUID sid=sessions.findSessionIdByTokenHash(hash).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_REFRESH_TOKEN"));
            // Scalar lookup avoids loading a stale session entity before acquiring locks.
            Long memberId=authSessions.findOwnerId(sid).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION"));
            if(expectedSid!=null&&(!expectedSid.equals(sid)||!expectedMemberId.equals(memberId)))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"SESSION_SCOPE_DENIED");
            Member member=members.lockById(memberId).orElseThrow(AuthService::invalidHouseholdCredentials);
            AuthSession session=authSessions.lockById(sid).orElseThrow(AuthService::invalidHouseholdCredentials);
            if(member.isPersonal()||!memberId.equals(session.memberId)||session.occupancyVersion==null||session.revoked||!session.expiresAt.isAfter(Instant.now()))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
            householdAuthorization.requireSession(memberId,sid,session.occupancyVersion);
            try{
                if(!cache.isHouseholdActive(sid,memberId,session.occupancyVersion))
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_NOT_ACTIVE");
            }catch(DataAccessException ex){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"SESSION_STORE_UNAVAILABLE",ex);}
            RefreshSession token=sessions.findByTokenHash(hash).orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_REFRESH_TOKEN"));
            Instant now=Instant.now();
            if(!sid.equals(token.authSessionId)||!memberId.equals(token.memberId)||!token.expiresAt.isAfter(now))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_REFRESH_TOKEN");
            if(token.revoked){revokeSession(session);return null;}
            token.revoked=true;
            sessions.saveAndFlush(token);
            session.lastRefreshedAt=now;
            return issueScoped(member,session);
        });
        if(result==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"REFRESH_TOKEN_REUSED");
        return result;
    }

    public TokenResult login(String email, String password) {
        return login(email, password, null);
    }

    public TokenResult login(String email, String password, String userAgent) {
        UUID sessionId = UUID.randomUUID();
        TokenResult tokens = txTemplate.execute(status -> {
            String normalized=email.trim().toLowerCase(Locale.ROOT);
            Member member = (normalized.contains("@")?members.lockByEmail(normalized):members.lockPersonalByLoginId(LoginIdentifier.personalId(normalized)))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS"));
            requirePersonalAuthentication(member);
            // Both aliases share an account-wide budget; legacy alias and global limits still apply.
            if(personalLoginLimiter!=null)personalLoginLimiter.check("login-personal-member",member.id.toString(),10,60);
            if (!encoder.matches(password, member.passwordHash))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
            AuthSession session = new AuthSession(sessionId, member.id,
                    Instant.now().plus(Duration.ofDays(refreshDays)));
            session.deviceLabel = SessionDeviceLabel.from(userAgent);
            authSessions.save(session);
            return issue(member, session);
        });
        // Fail closed if Redis is unavailable: never send tokens with an inactive sid.
        try {
            // The DB session is committed. Serialize activation with revocation.
            txTemplate.execute(status -> {
                AuthSession stored = authSessions.lockById(sessionId)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
                if (stored.revoked || !stored.expiresAt.isAfter(Instant.now()))
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION");
                cache.activate(stored.id, stored.memberId, stored.expiresAt);
                return null;
            });
            return tokens;
        } catch (RuntimeException redisFailure) {
            // DB already committed. Compensate persistently so cache rebuild cannot revive it.
            try {
                txTemplate.execute(status -> {
                    AuthSession stored = authSessions.lockById(sessionId).orElse(null);
                    if (stored != null) {
                        stored.revoked = true;
                        stored.revokedAt = Instant.now();
                        sessions.revokeByAuthSessionId(stored.id);
                    }
                    return null;
                });
            } catch (RuntimeException compensationFailure) {
                redisFailure.addSuppressed(compensationFailure);
            }
            try {
                cache.revoke(sessionId);
            } catch (RuntimeException cleanupFailure) {
                redisFailure.addSuppressed(cleanupFailure);
            }
            if (redisFailure instanceof ResponseStatusException rse) throw rse;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "SESSION_STORE_UNAVAILABLE", redisFailure);
        }
    }

    public TokenResult refresh(String raw) {
        return refresh(raw, null, null);
    }

    // 의도적으로 @Transactional을 붙이지 않는다.
    // 재사용 탐지 시 DB 회수를 커밋하고 난 뒤 401을 반환해야 한다.
    public TokenResult refresh(String raw, UUID expectedSid, Long expectedMemberId) {
        // Select the refresh path from the stored session, never from client claims.
        boolean household=Boolean.TRUE.equals(txTemplate.execute(status->sessions.findSessionIdByTokenHash(sha(raw))
            .flatMap(authSessions::findOccupancyVersion).isPresent()));
        if(household)return refreshHousehold(raw,expectedSid,expectedMemberId);
        if ((expectedSid == null) != (expectedMemberId == null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        String hash = sha(raw);
        TokenResult result = txTemplate.execute(status -> {
            UUID sid = sessions.findSessionIdByTokenHash(hash)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN"));
            AuthSession session = authSessions.lockById(sid)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
            // The personal refresh path never rotates household credentials.
            if (session.occupancyVersion != null)
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION");
            // 세션을 먼저 잠그고 실제 토큰 엔티티를 조회한다.
            RefreshSession token = sessions.findByTokenHash(hash)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN"));
            if (!session.id.equals(token.authSessionId) || !session.memberId.equals(token.memberId))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
            // 기존 탭의 갱신이 다른 계정/세션의 쿠키를 회전시키는 것을 방지한다.
            // 예상 SID/memberId는 인증 자격 증명이 아니라 추가적인 일치 조건이다.
            if (expectedSid != null && (!expectedSid.equals(session.id) || !expectedMemberId.equals(session.memberId)))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SESSION_SCOPE_DENIED");
            Instant now = Instant.now();
            if (session.revoked || !session.expiresAt.isAfter(now) || !token.expiresAt.isAfter(now))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
            if (!isCacheActive(session.id, session.memberId))
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_NOT_ACTIVE");
            // 활성 세션에서 이미 사용된(회전된) 토큰을 다시 제출하면 해당 SID만 회수한다.
            // 정상 동시 요청/응답 유실도 재사용으로 판단될 수 있으므로 재로그인 정책을 적용한다.
            if (token.revoked) {
                revokeSession(session);
                return null;
            }
            token.revoked = true;
            sessions.saveAndFlush(token);
            Member member = members.findById(session.memberId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
            session.lastRefreshedAt = now;
            return issue(member, session);
        });
        if (result == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "REFRESH_TOKEN_REUSED");
        return result;
    }

    @Transactional
    public Map<String,Object> currentHousehold(long memberId,UUID sid,long version){
        var scope=householdAuthorization.requireSession(memberId,sid,version);
        var member=members.findById(memberId).orElseThrow(AuthService::invalidHouseholdCredentials);
        return householdMemberView(member,memberships.findActiveScopes(memberId),scope);
    }

    @Transactional
    public void logoutHousehold(Long memberId,UUID sid,long version,String raw){
        members.lockById(memberId).orElseThrow(AuthService::invalidHouseholdCredentials);
        AuthSession session=authSessions.lockById(sid).orElseThrow(AuthService::invalidHouseholdCredentials);
        householdAuthorization.requireSession(memberId,sid,version);
        if(!Objects.equals(session.occupancyVersion,version))throw invalidHouseholdCredentials();
        requireMatchingCookie(session,memberId,sid,raw);
        revokeSession(session);
    }

    @Transactional
    public void logout(Long memberId, UUID sid, String raw) {
        AuthSession session = authSessions.lockById(sid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        requireMatchingCookie(session, memberId, sid, raw);
        revokeSession(session);
    }

    @Transactional
    public void logoutAll(Long memberId, UUID sid, String raw) {
        // 단일 세션을 먼저 잠근 후 전체 세션을 잠그는 역순 Lock을 피한다.
        List<AuthSession> active = authSessions.lockActiveByMemberId(memberId);
        AuthSession requesting = active.stream().filter(s -> s.id.equals(sid)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        // 기존 Bearer A + 다른 탭의 Cookie B로 전체 로그아웃/쿠키 삭제 금지.
        requireMatchingCookie(requesting, memberId, sid, raw);
        for (AuthSession session : active) revokeSession(session);
    }

    // Internal authorization-change revocation; never expose as a public endpoint.
    @Transactional
    public void revokeMemberSessions(Long memberId) {
        for (AuthSession session : authSessions.lockActiveByMemberId(memberId)) {
            revokeSession(session);
        }
    }

    public record SessionView(UUID sessionId, String deviceLabel, Instant createdAt,
                              Instant lastRefreshedAt, Instant expiresAt, boolean current) {}

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<SessionView> listActiveSessions(Long memberId, UUID currentSid) {
        Instant now = Instant.now();
        List<SessionView> result = new ArrayList<>();
        for (AuthSession session : authSessions
                .findByMemberIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDescIdAsc(memberId, now)) {
            if (!isCacheActive(session.id, memberId)) continue;
            result.add(new SessionView(session.id, session.deviceLabel, session.createdAt,
                    session.lastRefreshedAt, session.expiresAt, session.id.equals(currentSid)));
        }
        if (result.stream().noneMatch(SessionView::current))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_NOT_ACTIVE");
        // Stable sort: current first, otherwise the repository's descending creation order.
        result.sort(Comparator.comparing((SessionView view) -> !view.current()));
        return result;
    }

    @Transactional
    public UUID revokeOtherSession(Long memberId, UUID currentSid, String raw, UUID targetSid) {
        List<AuthSession> active = lockSessionManagementScope(memberId, currentSid, raw);
        if (currentSid.equals(targetSid))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        AuthSession target = active.stream()
                .filter(s -> s.id.equals(targetSid) && s.expiresAt.isAfter(Instant.now()))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND"));
        revokeSession(target);
        return target.id;
    }

    @Transactional
    public List<UUID> revokeOtherSessions(Long memberId, UUID currentSid, String raw) {
        List<AuthSession> active = lockSessionManagementScope(memberId, currentSid, raw);
        Instant now = Instant.now();
        List<UUID> revoked = new ArrayList<>();
        for (AuthSession session : active) {
            if (session.id.equals(currentSid) || !session.expiresAt.isAfter(now)) continue;
            revokeSession(session);
            revoked.add(session.id);
        }
        return revoked;
    }

    private List<AuthSession> lockSessionManagementScope(Long memberId, UUID currentSid, String raw) {
        // Same member -> ordered session lock sequence as password change.
        // Also serializes a concurrent new login for this member.
        members.lockById(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        List<AuthSession> active = authSessions.lockActiveByMemberId(memberId);
        AuthSession current = active.stream().filter(s -> s.id.equals(currentSid)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        requireMatchingCookie(current, memberId, currentSid, raw);
        if (!isCacheActive(currentSid, memberId))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_NOT_ACTIVE");
        return active;
    }

    private void requireMatchingCookie(AuthSession session, Long memberId, UUID sid, String raw) {
        if (!session.memberId.equals(memberId) || !session.id.equals(sid))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SESSION_SCOPE_DENIED");
        if (session.revoked || !session.expiresAt.isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION");
        if (raw == null || raw.isBlank())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "REFRESH_COOKIE_MISSING");
        // 다른 SID의 토큰 행을 잠그지 않기 위해 스칼라 조회로 먼저 확인한다.
        UUID cookieSid = sessions.findSessionIdByTokenHash(sha(raw))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN"));
        if (!sid.equals(cookieSid))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SESSION_SCOPE_DENIED");
        RefreshSession token = sessions.findByTokenHash(sha(raw))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN"));
        if (!memberId.equals(token.memberId) || !sid.equals(token.authSessionId))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "SESSION_SCOPE_DENIED");
        if (!token.expiresAt.isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
        // 회수 요청은 같은 SID의 회전된 토큰도 허용한다. 유효 JWT + 같은 SID가 필요하며
        // 새로운 토큰을 발급하지 않는다. 타 세션의 Cookie는 절대 삭제하지 않는다.
    }

    private boolean isCacheActive(UUID sid, Long memberId) {
        try {
            return cache.isActive(sid, memberId);
        } catch (DataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "SESSION_STORE_UNAVAILABLE", ex);
        }
    }

    private void revokeSession(AuthSession session) {
        // Redis 접근 실패만 503으로 분류한다. DB 예외를 숨기지 않는다.
        try {
            cache.revoke(session.id);
        } catch (DataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "SESSION_STORE_UNAVAILABLE", ex);
        }
        session.revoked = true;
        session.revokedAt = Instant.now();
        authSessions.save(session);
        sessions.revokeByAuthSessionId(session.id);
    }

    // The personal authentication path never accepts a household account.
    static void requirePersonalAuthentication(Member member) {
        if (!member.isPersonal())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
    }

    private Map<String,Object> memberView(Member member, Object scopes) {
        Map<String,Object> view = new LinkedHashMap<>();
        view.put("id",member.id);
        view.put("email",member.email);
        view.put("name",member.displayName);
        view.put("platformAdmin",member.platformAdmin);
        view.put("emailVerified",member.emailVerified);
        view.put("memberships",scopes);
        view.put("accountType",member.accountType);
        view.put("loginId",member.loginId);
        view.put("mustChangePassword",member.mustChangePassword);
        return view;
    }

    private Map<String,Object> householdMemberView(Member member,List<Map<String,Object>> scopes,HouseholdAuthorizationService.Scope scope){
        if(member.isPersonal()||member.platformAdmin||member.mustChangePassword||scope.memberId()!=member.id||
                scopes.size()!=1||!"USER".equals(scopes.getFirst().get("role"))||
                !"BUILDING".equals(scopes.getFirst().get("organizationKind"))||
                !Objects.equals(scopes.getFirst().get("organizationId"),scope.organizationId())||
                !Objects.equals(scopes.getFirst().get("membershipId"),scope.membershipId()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
        var view=memberView(member,scopes);
        view.put("occupancyVersion",scope.occupancyVersion());
        var householdView = new LinkedHashMap<String,Object>();
        householdView.put("organizationId", scope.organizationId());
        householdView.put("complexId", scope.complexId());
        householdView.put("locationId", scope.locationId());
        householdAuthorization.displayName(scope).ifPresent(name -> householdView.put("complexName", name));
        view.put("householdScope", householdView);
        return view;
    }

    private TokenResult issue(Member member, AuthSession session) {
        // Personal issuance must not bypass the household-specific path.
        requirePersonalAuthentication(member);
        return issueScoped(member,session);
    }

    private TokenResult issueScoped(Member member, AuthSession session) {
        if(member.isPersonal() && session.occupancyVersion!=null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
        HouseholdAuthorizationService.Scope householdScope=null;
        if(!member.isPersonal()) {
            if(session.occupancyVersion==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
            householdScope=householdAuthorization.requireSession(member.id,session.id,session.occupancyVersion);
        }
        Instant now = Instant.now();
        Instant accessExpiry = now.plus(Duration.ofMinutes(accessMinutes));
        if (accessExpiry.isAfter(session.expiresAt)) accessExpiry = session.expiresAt;
        long expiresIn = Duration.between(now, accessExpiry).getSeconds();
        if (expiresIn <= 0)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_EXPIRED");
        var orgs = memberships.findActiveScopes(member.id);
        var view=householdScope==null?memberView(member,orgs):householdMemberView(member,orgs,householdScope);
        JwtClaimsSet.Builder claimsBuilder = JwtClaimsSet.builder()
                .issuer(issuer).audience(List.of(audience)).issuedAt(now)
                .expiresAt(accessExpiry)
                .subject(member.id.toString()).claim("sid", session.id.toString())
                .claim("platform_admin", member.platformAdmin)
                .claim("account_type", member.accountType)
                .claim("memberships", orgs);
        if(member.isPersonal()) claimsBuilder.claim("email",member.email);
        else claimsBuilder.claim("occupancy_version",session.occupancyVersion);
        JwtClaimsSet claims=claimsBuilder.build();
        String access = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).keyId("fixops-key-1").build(), claims)).getTokenValue();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant refreshExpiry = now.plus(Duration.ofDays(refreshDays));
        if (refreshExpiry.isAfter(session.expiresAt)) refreshExpiry = session.expiresAt;
        sessions.save(new RefreshSession(UUID.randomUUID(), session.id, member.id, sha(refresh), refreshExpiry));
        return new TokenResult(access, refresh, expiresIn, refreshExpiry, session.id,
                view);
    }

    @Transactional
    public Map<String,Object> currentMember(long id) {
        Member member=members.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,"INVALID_SESSION"));
        var active=memberships.findActiveScopes(id);
        requirePersonalAuthentication(member);
        return memberView(member, active);
    }

    @Transactional
    public Map<String, Object> updateProfile(Long memberId, String name) {
        String normalized = name.strip();
        if (normalized.isBlank() || normalized.length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        Member member = members.lockById(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        member.displayName = normalized;
        return currentMember(memberId);
    }

    @Transactional
    public void changePassword(Long memberId, UUID sid, String raw,
                               String currentPassword, String newPassword) {
        // New passwords must fit BCrypt's UTF-8 limit, without truncation.
        if (newPassword.length() < 12 || newPassword.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        Member member = members.lockById(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        List<AuthSession> active = authSessions.lockActiveByMemberId(memberId);
        AuthSession requesting = active.stream().filter(s -> s.id.equals(sid)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION"));
        requireMatchingCookie(requesting, memberId, sid, raw);
        if (!isCacheActive(sid, memberId))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "SESSION_NOT_ACTIVE");
        if (!encoder.matches(currentPassword, member.passwordHash))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        if (encoder.matches(newPassword, member.passwordHash))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        member.passwordHash = encoder.encode(newPassword);
        for (AuthSession session : active) revokeSession(session);
    }

    private String sha(String raw) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public record TokenResult(String accessToken, String refreshToken, long expiresIn,
                              Instant refreshExpiresAt, UUID sessionId, Map<String, Object> member) {
        public Map<String, Object> publicBody() {
            return Map.of("accessToken", accessToken, "tokenType", "Bearer", "expiresIn", expiresIn,
                    "sessionId", sessionId, "member", member);
        }
    }
}
