package com.fixops.member.security;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class PasswordResetOriginTest {
    private final AuthOriginFilter filter=new AuthOriginFilter("http://localhost:8088");
    @ParameterizedTest @ValueSource(strings={"request","verify","confirm"})
    void protectsEveryResetPath(String action) throws Exception {
        String path="/members/password/reset/"+action;
        for(int mode=0;mode<3;mode++) {
            var req=new MockHttpServletRequest("POST",path); req.setServletPath(path);
            if(mode!=0) req.addHeader("Origin","http://localhost:8088");
            if(mode!=1) req.addHeader("X-FixOps-CSRF","1");
            var res=new MockHttpServletResponse(); var chain=new MockFilterChain(); filter.doFilter(req,res,chain);
            assertEquals(mode==2?200:403,res.getStatus());
            if(mode==2) assertSame(req,chain.getRequest()); else assertNull(chain.getRequest());
        }
    }
}
