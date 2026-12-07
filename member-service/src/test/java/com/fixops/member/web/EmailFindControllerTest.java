package com.fixops.member.web;
import com.fixops.member.service.EmailFindService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class EmailFindControllerTest {
    private final EmailFindService service=mock(EmailFindService.class);
    private final EmailFindController controller=new EmailFindController(service);
    @Test void requestIsNotCachedAndDoesNotSetCookie(){String phone="01012345678";when(service.request(phone)).thenReturn(Map.of("challengeId",UUID.randomUUID(),"expiresInSeconds",300));var response=controller.request(new EmailFindController.Request(phone));assertEquals("no-store",response.getHeaders().getCacheControl());assertNull(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE));verify(service).request(phone);}
    @Test void verifyFailureDoesNotSetCookie(){UUID id=UUID.randomUUID();when(service.verify("Tester","01012345678",id,"012345")).thenReturn(Map.of("verified",false));var response=controller.verify(new EmailFindController.Verify("Tester","01012345678",id,"012345"));assertEquals(200,response.getStatusCode().value());assertEquals(Map.of("verified",false),response.getBody().get("data"));assertNull(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE));assertEquals("no-store",response.getHeaders().getCacheControl());}
}
