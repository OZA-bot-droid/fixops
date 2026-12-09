package com.fixops.inventory.stock.client;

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

class HttpWorkOrderClientContractTest {
    private static final String KEY="x".repeat(48);
    private static final String TOKEN="Bearer contract-test";
    private HttpServer server;
    private String url;
    private final AtomicReference<String> request=new AtomicReference<>();
    private final AtomicReference<String> headers=new AtomicReference<>();
    private final AtomicReference<String> response=new AtomicReference<>();
    private final AtomicInteger status=new AtomicInteger(200);
    private final AtomicInteger calls=new AtomicInteger();
    private final AtomicInteger redirected=new AtomicInteger();
    private final AtomicInteger delay=new AtomicInteger();

    @BeforeEach void start() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/work-orders/81/inventory-check",ex->{
            try {
                calls.incrementAndGet();
                request.set(ex.getRequestMethod()+" "+ex.getRequestURI()+" "+new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
                headers.set(ex.getRequestHeaders().getFirst("Authorization")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service")+"|"+ex.getRequestHeaders().getFirst("X-FixOps-Service-Key"));
                if(delay.get()>0) try {Thread.sleep(delay.get());} catch(InterruptedException e){Thread.currentThread().interrupt();}
                if(status.get()==307)ex.getResponseHeaders().set("Location","/work-orders/81");
                ex.getResponseHeaders().set("Content-Type","application/json");
                byte[] bytes=response.get().getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status.get(),bytes.length);
                ex.getResponseBody().write(bytes);
            } finally {ex.close();}
        });
        server.createContext("/work-orders/81",ex->{redirected.incrementAndGet();ex.sendResponseHeaders(200,-1);ex.close();});
        response.set(valid(81,20,30,"ASSIGNED"));
        server.start();
        url="http://127.0.0.1:"+server.getAddress().getPort();
    }
    @AfterEach void stop(){if(server!=null)server.stop(0);}
    private String valid(long id,long org,long complex,String state){
        return """
            {"success":true,"data":{"id":%d,"organizationId":%d,"complexId":%d,"status":"%s","assignedTo":5}}
            """.formatted(id,org,complex,state);
    }
    private HttpWorkOrderClient client(){return new HttpWorkOrderClient(url,KEY,1000,2000);}
    private WorkOrderCaller caller(){return new WorkOrderCaller(TOKEN,30L);}
    @Test void sendsExactInternalContract(){
        var result=client().findWorkOrder(20,81,caller()).orElseThrow();
        assertEquals(81L,result.workOrderId());
        assertTrue(result.canUseParts());
        assertEquals(TOKEN+"|inventory|"+KEY,headers.get());
        assertTrue(request.get().startsWith("POST /internal/work-orders/81/inventory-check "));
        assertTrue(request.get().contains("\"organizationId\":20"));
        assertTrue(request.get().contains("\"complexId\":30"));
        assertEquals(1,calls.get());
    }
    @Test void mapsErrorsWithoutFallback(){
        var client=client();
        status.set(401);assertThrows(UnauthenticatedException.class,()->client.findWorkOrder(20,81,caller()));
        status.set(403);assertThrows(OrgAccessDeniedException.class,()->client.findWorkOrder(20,81,caller()));
        status.set(404);assertTrue(client.findWorkOrder(20,81,caller()).isEmpty());
        status.set(500);assertThrows(DependencyUnavailableException.class,()->client.findWorkOrder(20,81,caller()));
        assertEquals(0,redirected.get());
    }
    @Test void rejectsInvalidSuccessPayloads(){
        var client=client();
        for(String body:new String[]{valid(82,20,30,"ASSIGNED"),valid(81,21,30,"ASSIGNED"),valid(81,20,31,"ASSIGNED"),valid(81,20,30,"UNKNOWN"),"{", "{\"success\":false}", "{\"success\":true,\"data\":null}"}){
            response.set(body);
            assertThrows(DependencyUnavailableException.class,()->client.findWorkOrder(20,81,caller()),body);
        }
    }
    @Test void missingCredentialsNeverSendRequest(){
        assertThrows(DependencyUnavailableException.class,()->new HttpWorkOrderClient(url,"",1000,2000).findWorkOrder(20,81,caller()));
        assertThrows(UnauthenticatedException.class,()->client().findWorkOrder(20,81,new WorkOrderCaller(null,30L)));
        assertEquals(0,calls.get());
    }
    @Test void neverFollowsRedirect(){
        status.set(307);
        response.set(valid(81,20,30,"ASSIGNED"));
        assertThrows(DependencyUnavailableException.class,()->client().findWorkOrder(20,81,caller()));
        assertEquals(1,calls.get());
        assertEquals(0,redirected.get());
    }
    @Test void readTimeoutFailsClosed(){
        delay.set(500);
        assertThrows(DependencyUnavailableException.class,()->new HttpWorkOrderClient(url,KEY,1000,100).findWorkOrder(20,81,caller()));
    }
}
