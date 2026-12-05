package com.fixops.member.web;
import com.fixops.member.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PasswordResetControllerTest {
    private final PasswordResetService reset=mock(PasswordResetService.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final PasswordResetController controller=new PasswordResetController(reset,limiter);
    @Test void requestNormalizesAndRateLimits(){
        var response=controller.request(new PasswordResetController.Request("TEST@example.com"));
        verify(limiter).check("password-reset-request-email","test@example.com",1,60);
        verify(limiter).check("password-reset-request-hour","test@example.com",5,3600);
        verify(reset).request("test@example.com"); assertEquals("no-store",response.getHeaders().getCacheControl());
    }
    @Test void verifyRateLimitPreventsServiceInvocation(){
        doThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"RATE_LIMITED")).when(limiter).check("password-reset-verify-email","test@example.com",5,300);
        assertThrows(ResponseStatusException.class,()->controller.verify(new PasswordResetController.Verify("test@example.com","012345"))); verifyNoInteractions(reset);
    }
    @Test void confirmDoesNotClearUnrelatedCookie(){
        var response=controller.confirm(new PasswordResetController.Confirm("test@example.com","a".repeat(43),"new-password-123"));
        verify(reset).confirm("test@example.com","a".repeat(43),"new-password-123");
        assertFalse(response.getHeaders().containsHeader(HttpHeaders.SET_COOKIE)); assertEquals("no-store",response.getHeaders().getCacheControl());
    }
}
