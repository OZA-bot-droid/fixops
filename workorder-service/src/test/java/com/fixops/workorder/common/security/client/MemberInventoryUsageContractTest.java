package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class MemberInventoryUsageContractTest {
    private static final String KEY="w".repeat(48);
    private static final String TOKEN="Bearer contract-test";
    private HttpServer server;
    private MemberAuthorizationClient client;
    private final AtomicReference<String> body=new AtomicReference<>();
    private final AtomicReference<String> request=new AtomicReference<>();
    private final AtomicReference<String> headers=new AtomicReference<>();
    private final AtomicInteger status=new AtomicInteger(200);

    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/authorization/inventory-operation/check",ex->{
            try {
                request.set(ex.getRequestMethod()+" "+ex.getRequestURI()+" "+new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                headers.set(ex.getRequestHeaders().getFirst("Authorization")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service-Key"));
                ex.getResponseHeaders().set("Content-Type","application/json");
                byte[] bytes=body.get().getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status.get(),bytes.length);
                ex.getResponseBody().write(bytes);
            } finally {ex.close();}
        });
        body.set(valid());
        server.start();
        client=new MemberAuthorizationClient("http://127.0.0.1:"+server.getAddress().getPort(),KEY);
    }
    @AfterEach void stop(){if(server!=null)server.stop(0);}
    private String valid(){return """
        {"success":true,"data":{"memberId":5,"membershipId":9,"organizationId":20,"complexId":30,"organizationKind":"BUILDING","role":"ADMIN","allowed":true,"accountType":"PERSONAL","adminKind":"DELEGATED","operation":"STOCK_USAGE_CHECK"}}
        """;}
    @Test void usesOnlyStockUsageCheckContract(){
        var decision=client.checkInventoryUsage(TOKEN,20L,30L);
        assertEquals(MemberRole.ADMIN,decision.role());
        assertEquals(5L,decision.memberId());
        assertEquals(TOKEN+"|workorder|"+KEY,headers.get());
        assertTrue(request.get().startsWith("POST /internal/authorization/inventory-operation/check "));
        assertTrue(request.get().contains("\"operation\":\"STOCK_USAGE_CHECK\""));
        assertTrue(request.get().contains("\"organizationId\":20"));
        assertTrue(request.get().contains("\"complexId\":30"));
    }
    @Test void acceptsScopedTechnician(){
        body.set(valid().replace("\"ADMIN\"","\"TECHNICIAN\"").replace("\"DELEGATED\"","null"));
        assertEquals(MemberRole.TECHNICIAN,client.checkInventoryUsage(TOKEN,20L,30L).role());
    }
    @Test void rejectsMismatchedAuthorization(){
        for(String payload:new String[]{valid().replace("STOCK_USAGE_CHECK","WORKORDER_READ"),valid().replace("\"organizationId\":20","\"organizationId\":21"),valid().replace("\"complexId\":30","\"complexId\":31"),valid().replace("PERSONAL","HOUSEHOLD"),valid().replace("DELEGATED","UNKNOWN"),valid().replace("\"allowed\":true","\"allowed\":false")}){
            body.set(payload);
            assertEquals(ErrorCode.ORG_ACCESS_DENIED,assertThrows(BusinessException.class,()->client.checkInventoryUsage(TOKEN,20L,30L)).getErrorCode());
        }
    }
    @Test void rejectsRedirectWithValidAuthorizationBody(){
        status.set(307);
        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE,assertThrows(BusinessException.class,()->client.checkInventoryUsage(TOKEN,20L,30L)).getErrorCode());
    }
    @Test void mapsHttpFailures(){
        for(int code:new int[]{401,403,500}){
            status.set(code);
            var expected=code==401?ErrorCode.UNAUTHENTICATED:code==403?ErrorCode.ORG_ACCESS_DENIED:ErrorCode.DEPENDENCY_UNAVAILABLE;
            assertEquals(expected,assertThrows(BusinessException.class,()->client.checkInventoryUsage(TOKEN,20L,30L)).getErrorCode());
        }
    }
}
