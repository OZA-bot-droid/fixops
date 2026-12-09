package com.fixops.inventory.common.security;

import com.fixops.inventory.common.exception.DependencyUnavailableException;
import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.exception.auth.UnauthenticatedException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.fixops.inventory.common.security.InventoryAuthorization.Operation.*;

class InventoryMemberHttpContractTest {
    private static final String KEY="i".repeat(48), TOKEN="Bearer fixture";
    private HttpServer server;
    private String url;
    private InventoryAuthorization auth;
    private final AtomicInteger calls=new AtomicInteger(), redirects=new AtomicInteger(), status=new AtomicInteger(200);
    private final AtomicReference<String> body=new AtomicReference<>(), request=new AtomicReference<>(), headers=new AtomicReference<>();
    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/authorization/inventory-operation/check",ex->{
            try {
                calls.incrementAndGet();
                request.set(ex.getRequestMethod()+" "+ex.getRequestURI()+" "+new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                headers.set(ex.getRequestHeaders().getFirst("Authorization")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service-Key"));
                ex.getResponseHeaders().set("Content-Type","application/json");
                if(status.get()==307)ex.getResponseHeaders().set("Location","/fallback");
                byte[] bytes=body.get().getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status.get(),bytes.length);
                ex.getResponseBody().write(bytes);
            } finally {ex.close();}
        });
        server.createContext("/fallback",ex->{redirects.incrementAndGet();ex.sendResponseHeaders(200,-1);ex.close();});
        body.set(valid("STOCK_WRITE"));
        server.start();
        url="http://127.0.0.1:"+server.getAddress().getPort();
        auth=new InventoryAuthorization(url,KEY);
    }
    @AfterEach void stop(){if(server!=null)server.stop(0);}
    private String valid(String operation){return """
        {"success":true,"data":{"memberId":5,"membershipId":9,"organizationId":20,"complexId":30,"organizationKind":"BUILDING","role":"ADMIN","allowed":true,"accountType":"PERSONAL","adminKind":"DELEGATED","operation":"%s"}}
        """.formatted(operation);}
    @Test void everyOperationUsesExactInternalContract(){
        for(var op:InventoryAuthorization.Operation.values()){
            body.set(valid(op.name()));
            assertNotNull(auth.requireOperation(TOKEN,20L,30L,op));
            assertEquals(TOKEN+"|inventory|"+KEY,headers.get());
            assertTrue(request.get().startsWith("POST /internal/authorization/inventory-operation/check "));
            assertTrue(request.get().contains("\"operation\":\""+op.name()+"\""));
            assertTrue(request.get().contains("\"organizationId\":20"));
            assertTrue(request.get().contains("\"complexId\":30"));
        }
        assertEquals(10,calls.get());
    }
    @Test void technicianAndFactoryScopesAreExplicit(){
        body.set(valid("STOCK_USAGE").replace("\"ADMIN\"","\"TECHNICIAN\"").replace("\"DELEGATED\"","null"));
        assertNotNull(auth.requireOperation(TOKEN,20L,30L,STOCK_USAGE));
        body.set(valid("STOCK_WRITE").replace("\"ADMIN\"","\"TECHNICIAN\"").replace("\"DELEGATED\"","null"));
        assertThrows(OrgAccessDeniedException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        body.set(valid("STOCK_WRITE").replace("BUILDING","FACTORY").replace("\"complexId\":30","\"complexId\":null"));
        assertNotNull(auth.requireOperation(TOKEN,20L,null,STOCK_WRITE));
    }
    @Test void invalidDecisionFailsClosed(){
        for(String payload:new String[]{valid("PART_READ"),valid("STOCK_WRITE").replace("\"organizationId\":20","\"organizationId\":21"),valid("STOCK_WRITE").replace("\"complexId\":30","\"complexId\":31"),valid("STOCK_WRITE").replace("PERSONAL","HOUSEHOLD"),valid("STOCK_WRITE").replace("DELEGATED","UNKNOWN"),valid("STOCK_WRITE").replace("\"allowed\":true","\"allowed\":false")}){
            body.set(payload);
            assertThrows(OrgAccessDeniedException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        }
    }
    @Test void httpErrorsAndRedirectNeverAuthorize(){
        status.set(401);assertThrows(UnauthenticatedException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        status.set(403);assertThrows(OrgAccessDeniedException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        for(int code:new int[]{307,404,500,503}){
            status.set(code);
            assertThrows(DependencyUnavailableException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        }
        assertEquals(0,redirects.get());
        status.set(200);
        for(String payload:new String[]{"{","{}","{\"success\":false}"}){
            body.set(payload);
            assertThrows(DependencyUnavailableException.class,()->auth.requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        }
    }
    @Test void missingCredentialsAndInvalidScopeDoNotCallMember(){
        assertThrows(DependencyUnavailableException.class,()->new InventoryAuthorization(url,"").requireOperation(TOKEN,20L,30L,STOCK_WRITE));
        assertThrows(UnauthenticatedException.class,()->auth.requireOperation(null,20L,30L,STOCK_WRITE));
        assertThrows(IllegalArgumentException.class,()->auth.requireOperation(TOKEN,0L,30L,STOCK_WRITE));
        assertEquals(0,calls.get());
    }
}
