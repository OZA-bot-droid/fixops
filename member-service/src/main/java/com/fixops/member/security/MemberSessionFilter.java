package com.fixops.member.security;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.HouseholdAuthorizationService;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.oauth2.jwt.Jwt;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.UUID;

// Bearer JWT의 서명/만료/issuer/audience 검증 이후, Member API 권한 검사 이전에 실행된다.
// Gateway 우회 호출에도 Redis SID 검증을 유지한다.
final class MemberSessionFilter extends OncePerRequestFilter {
    private final AuthSessionCache sessions;
    private final HouseholdAuthorizationService households;
    MemberSessionFilter(AuthSessionCache sessions) { this(sessions,null); }
    MemberSessionFilter(AuthSessionCache sessions,HouseholdAuthorizationService households) {
        this.sessions=sessions;this.households=households;
    }

    // Household validation requires both Redis identity and live occupancy scope.
    boolean isHouseholdActive(Jwt jwt){
        if(households==null||!"HOUSEHOLD".equals(jwt.getClaims().get("account_type"))||
           !Boolean.FALSE.equals(jwt.getClaims().get("platform_admin"))||jwt.hasClaim("email"))return false;
        Object raw=jwt.getClaims().get("occupancy_version");
        if(!(raw instanceof Integer||raw instanceof Long))return false;
        long version=((Number)raw).longValue();
        try{
            String sidClaim=jwt.getClaimAsString("sid");
            UUID sid=UUID.fromString(sidClaim);
            long member=Long.parseLong(jwt.getSubject());
            if(version<=0||member<=0||!sid.toString().equals(sidClaim)||
                !Long.toString(member).equals(jwt.getSubject()))return false;
            if(!sessions.isHouseholdActive(sid,member,version))return false;
            households.requireSession(member,sid,version);
            return true;
        }catch(IllegalArgumentException|NullPointerException ex){return false;}
        catch(ResponseStatusException ex){
            if(ex.getStatusCode().value()==403||ex.getStatusCode().value()==401)return false;
            throw ex;
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken auth) {
            boolean active;
            try {
                UUID sid = UUID.fromString(auth.getToken().getClaimAsString("sid"));
                Long memberId = Long.valueOf(auth.getToken().getSubject());
                Object type=auth.getToken().getClaims().getOrDefault("account_type","PERSONAL");
                active = "HOUSEHOLD".equals(type)
                    ? HouseholdRoutePolicy.allows(request.getMethod(),request.getRequestURI()) && isHouseholdActive(auth.getToken())
                    : "PERSONAL".equals(type) && !auth.getToken().hasClaim("occupancy_version") && sessions.isActive(sid, memberId);
            } catch (IllegalArgumentException | NullPointerException invalidClaim) {
                active = false;
            } catch (DataAccessException ex) {
                SecurityContextHolder.clearContext();
                AuthSecurityErrors.write(request, response, 503, "SESSION_STORE_UNAVAILABLE", "인증 세션 저장소에 연결할 수 없습니다.");
                return;
            }
            if (!active) {
                SecurityContextHolder.clearContext();
                AuthSecurityErrors.write(request, response, 401, "SESSION_NOT_ACTIVE", "활성 인증 세션이 없습니다.");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
