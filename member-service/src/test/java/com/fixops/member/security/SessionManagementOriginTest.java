package com.fixops.member.security;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class SessionManagementOriginTest {
    @ParameterizedTest @ValueSource(strings={"revoke","revoke-others"})
    void originAndCsrfRequired(String action)throws Exception{
        for(int mode=0;mode<4;mode++){
            String path="/members/sessions/"+action;
            var req=new MockHttpServletRequest("POST",path);req.setServletPath(path);
            if(mode!=0)req.addHeader("Origin",mode==3?"https://untrusted.example.invalid":"http://localhost:8088");
            if(mode!=1)req.addHeader("X-FixOps-CSRF","1");
            var res=new MockHttpServletResponse();var chain=new MockFilterChain();
            new AuthOriginFilter("http://localhost:8088").doFilter(req,res,chain);
            assertEquals(mode==2?200:403,res.getStatus());
            if(mode==2)assertSame(req,chain.getRequest());else assertNull(chain.getRequest());
        }
    }
}
