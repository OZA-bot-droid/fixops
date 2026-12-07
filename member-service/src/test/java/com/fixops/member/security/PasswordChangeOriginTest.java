package com.fixops.member.security;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class PasswordChangeOriginTest {
    final AuthOriginFilter filter = new AuthOriginFilter("http://localhost:8088");
    void check(String origin,String csrf,boolean allowed) throws Exception {
        var req = new MockHttpServletRequest("POST","/members/password/change");
        req.setServletPath("/members/password/change");
        if(origin!=null) req.addHeader("Origin",origin);
        if(csrf!=null) req.addHeader("X-FixOps-CSRF",csrf);
        var res = new MockHttpServletResponse(); var chain = new MockFilterChain();
        filter.doFilter(req,res,chain);
        if(allowed) { assertEquals(200,res.getStatus()); assertSame(req,chain.getRequest()); }
        else { assertEquals(403,res.getStatus()); assertNull(chain.getRequest()); assertTrue(res.getContentAsString().contains("CSRF_REJECTED")); }
    }
    @Test void missingOrigin() throws Exception {check(null,"1",false);}
    @Test void foreignOrigin() throws Exception {check("https://example.invalid","1",false);}
    @Test void missingHeader() throws Exception {check("http://localhost:8088",null,false);}
    @Test void allowed() throws Exception {check("http://localhost:8088","1",true);}
}
