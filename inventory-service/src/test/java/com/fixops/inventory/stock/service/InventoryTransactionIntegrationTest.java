package com.fixops.inventory.stock.service;

import com.fixops.inventory.common.exception.DependencyUnavailableException;
import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.security.CurrentMember;
import com.fixops.inventory.request.exception.PartRequestReceiptConflictException;
import com.fixops.inventory.request.service.PartRequestService;
import com.fixops.inventory.stock.client.WorkOrderClient;
import com.fixops.inventory.stock.client.WorkOrderCaller;
import com.fixops.inventory.stock.client.WorkOrderInfo;
import com.fixops.inventory.stock.dto.*;
import com.fixops.inventory.stock.exception.IdempotencyKeyReuseException;
import com.fixops.inventory.stock.exception.InsufficientStockException;
import com.fixops.inventory.stock.exception.ReturnExceedsUsageException;
import com.fixops.inventory.stock.exception.UsageNotFoundException;
import com.fixops.inventory.part.exception.PartNotFoundException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryTransactionIntegrationTest {
    private static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
    private static DriverManagerDataSource ds;
    private JdbcTemplate db;
    private StockService stock;
    private PartRequestService requests;
    private CompensationService compensation;
    private WorkOrderClient workOrders;
    private long part;
    private static final long ORG=20L, ACTOR=5L;
    private static final String BEARER="Bearer test";
    private final CurrentMember technician = new CurrentMember(ACTOR,"TECHNICIAN",ORG,30L);

    @BeforeAll static void startDatabase() {
        postgres.start();
        ds = new DriverManagerDataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();
    }
    @AfterAll static void stopDatabase() { postgres.stop(); }

    @BeforeEach void reset() {
        db=new JdbcTemplate(ds);
        db.execute("TRUNCATE part, stock_balance, stock_movement, part_usage, part_request, part_request_image, part_image RESTART IDENTITY CASCADE");
        var tx=new DataSourceTransactionManager(ds);
        workOrders=mock(WorkOrderClient.class);
        stock=new StockService(ds,tx,workOrders);
        requests=new PartRequestService(ds,tx);
        compensation=new CompensationService(ds,tx);
        part=db.queryForObject("INSERT INTO part(organization_id,sku,name,safety_stock) VALUES (20,'SKU','Pump',2) RETURNING id",Long.class);
        db.update("INSERT INTO stock_balance(part_id,quantity) VALUES (?,10)",part);
    }

    private long request(int quantity,String type,String status) {
        return db.queryForObject("INSERT INTO part_request(organization_id,part_id,part_name,sku,quantity,request_type,status,safety_stock,requested_by) VALUES (20,?,'Pump','SKU',?,?,?,7,9) RETURNING id",Long.class,part,quantity,type,status);
    }
    private String requestStatus(long id) {
        return db.queryForObject("SELECT status FROM part_request WHERE id=?",String.class,id);
    }
    private int balance() {
        return db.queryForObject("SELECT quantity FROM stock_balance WHERE part_id=?",Integer.class,part);
    }
    private int movements() { return db.queryForObject("SELECT count(*) FROM stock_movement",Integer.class); }
    private int usages() { return db.queryForObject("SELECT count(*) FROM part_usage",Integer.class); }
    private int safety() { return db.queryForObject("SELECT safety_stock FROM part WHERE id=?",Integer.class,part); }

    @Test void rejectedCompositeAuthorizationRollsBackApprovalAndPartChange() {
        long id=request(0,"STOCK","REQUESTED");
        assertThrows(OrgAccessDeniedException.class,()->requests.approve(ORG,ACTOR,id,()->{throw new OrgAccessDeniedException();}));
        assertEquals("REQUESTED",requestStatus(id));
        assertNull(db.queryForObject("SELECT decided_by FROM part_request WHERE id=?",Long.class,id));
        assertEquals(2,safety());
        assertEquals(10,balance());
        assertEquals(0,movements());
        requests.approve(ORG,ACTOR,id,()->{});
        assertEquals("APPROVED",requestStatus(id));
        assertEquals(7,safety());
    }

    @Test void unavailableAuthorizationRollsBackReactivation() {
        db.update("UPDATE part SET status='INACTIVE' WHERE id=?",part);
        long id=request(1,"REACTIVATE","REQUESTED");
        assertThrows(DependencyUnavailableException.class,()->requests.approve(ORG,ACTOR,id,()->{throw new DependencyUnavailableException("member offline");}));
        assertEquals("REQUESTED",requestStatus(id));
        assertEquals("INACTIVE",db.queryForObject("SELECT status FROM part WHERE id=?",String.class,part));
        assertEquals(0,movements());
    }

    @Test void ordinaryApprovalAndReceiptAreSeparateAndLinkedAtomically() {
        long id=request(3,"STOCK","REQUESTED");
        requests.approve(ORG,ACTOR,id,()->fail("ordinary approval must not require PART_WRITE"));
        assertEquals(10,balance());
        var payload=new ReceiptRequest(part,3,"receipt-key-1","delivery",id);
        var first=stock.receive(ORG,ACTOR,payload);
        assertFalse(first.replayed());
        assertEquals(13,balance());
        assertEquals(first.movementId(),db.queryForObject("SELECT received_movement_id FROM part_request WHERE id=?",Long.class,id));
        assertTrue(stock.receive(ORG,ACTOR,payload).replayed());
        assertThrows(OrgAccessDeniedException.class,()->stock.receive(ORG,6L,payload));
        assertThrows(IdempotencyKeyReuseException.class,()->stock.receive(ORG,ACTOR,new ReceiptRequest(part,3,"receipt-key-1","different",id)));
        assertThrows(IdempotencyKeyReuseException.class,()->stock.receive(ORG,ACTOR,new ReceiptRequest(part,3,"receipt-key-1","delivery",null)));
        assertThrows(PartRequestReceiptConflictException.class,()->stock.receive(ORG,ACTOR,new ReceiptRequest(part,3,"receipt-key-2","delivery",id)));
        assertEquals(13,balance());
        assertEquals(1,movements());
    }

    @Test void workOrderFailureDoesNotMutateStockAndReplayRequiresOriginalActor() {
        var payload=new UsageRequest(81L,part,2,"usage-key-1");
        var caller=new WorkOrderCaller(BEARER,30L);
        when(workOrders.findWorkOrder(ORG,81L,caller)).thenThrow(new DependencyUnavailableException("offline"));
        assertThrows(DependencyUnavailableException.class,()->stock.use(technician,payload,BEARER));
        assertEquals(10,balance());
        assertEquals(0,movements());
        assertEquals(0,usages());
        doReturn(Optional.of(new WorkOrderInfo(81L,ORG,"IN_PROGRESS",ACTOR))).when(workOrders).findWorkOrder(ORG,81L,caller);
        assertFalse(stock.use(technician,payload,BEARER).replayed());
        org.mockito.Mockito.reset(workOrders);
        assertTrue(stock.use(technician,payload,BEARER).replayed());
        assertThrows(OrgAccessDeniedException.class,()->stock.use(new CurrentMember(6L,"TECHNICIAN",ORG,30L),payload,BEARER));
        assertThrows(IdempotencyKeyReuseException.class,()->stock.use(technician,new UsageRequest(81L,part,3,"usage-key-1"),BEARER));
        verifyNoInteractions(workOrders);
        assertEquals(8,balance());
        assertEquals(1,movements());
        assertEquals(1,usages());
    }

    @Test void batchReplayChecksEveryActor() {
        long second=db.queryForObject("INSERT INTO part(organization_id,sku,name) VALUES (20,'SKU2','Seal') RETURNING id",Long.class);
        db.update("INSERT INTO stock_balance(part_id,quantity) VALUES (?,10)",second);
        var payload=new UsageBatchRequest(81L,List.of(new UsageBatchItem(part,2),new UsageBatchItem(second,1)),"batch-key-1");
        when(workOrders.findWorkOrder(ORG,81L,new WorkOrderCaller(BEARER,30L))).thenReturn(Optional.of(new WorkOrderInfo(81L,ORG,"ASSIGNED",ACTOR)));
        assertFalse(stock.useBatch(technician,payload,BEARER).replayed());
        assertTrue(stock.useBatch(technician,payload,BEARER).replayed());
        assertThrows(OrgAccessDeniedException.class,()->stock.useBatch(new CurrentMember(6L,"ADMIN",ORG,30L),payload,BEARER));
        assertEquals(8,balance());
        assertEquals(9,db.queryForObject("SELECT quantity FROM stock_balance WHERE part_id=?",Integer.class,second));
        assertEquals(2,movements());
        assertEquals(2,usages());
    }

    @Test void returnReplayPreservesBalanceAndRejectsForeignActorAndChangedPayload() {
        when(workOrders.findWorkOrder(ORG,81L,new WorkOrderCaller(BEARER,30L)))
                .thenReturn(Optional.of(new WorkOrderInfo(81L,ORG,"IN_PROGRESS",ACTOR)));
        stock.use(technician,new UsageRequest(81L,part,3,"usage-return-1"),BEARER);
        long usage=db.queryForObject("SELECT id FROM part_usage WHERE organization_id=? AND operation_key=?",Long.class,ORG,"usage-return-1");
        assertEquals(7,balance());
        var payload=new ReturnRequest(usage,2,"return-key-1","unused");
        var first=compensation.returnUsage(technician,payload);
        assertFalse(first.replayed());
        assertEquals(2,first.returnedTotal());
        assertEquals(9,balance());
        var replay=compensation.returnUsage(technician,new ReturnRequest(usage,2,"return-key-1"," unused "));
        assertTrue(replay.replayed());
        assertEquals(first.movementId(),replay.movementId());
        assertThrows(OrgAccessDeniedException.class,()->compensation.returnUsage(new CurrentMember(6L,"ADMIN",ORG,30L),payload));
        assertThrows(UsageNotFoundException.class,()->compensation.returnUsage(new CurrentMember(ACTOR,"ADMIN",99L,null),payload));
        assertThrows(IdempotencyKeyReuseException.class,()->compensation.returnUsage(technician,new ReturnRequest(usage,2,"return-key-1","different")));
        assertThrows(IdempotencyKeyReuseException.class,()->compensation.returnUsage(technician,new ReturnRequest(usage,1,"return-key-1","unused")));
        assertThrows(ReturnExceedsUsageException.class,()->compensation.returnUsage(technician,new ReturnRequest(usage,2,"return-key-2","excess")));
        assertEquals(9,balance());
        assertEquals(2,movements());
        assertEquals(1,usages());
        assertEquals(2,db.queryForObject("SELECT quantity_delta FROM stock_movement WHERE movement_type='STOCK_RETURN'",Integer.class));
        assertEquals(ACTOR,db.queryForObject("SELECT created_by FROM stock_movement WHERE movement_type='STOCK_RETURN'",Long.class));
        assertEquals(-1,db.queryForObject("SELECT sum(quantity_delta) FROM stock_movement WHERE part_id=?",Integer.class,part));
        assertEquals("ACTIVE",db.queryForObject("SELECT status FROM part_usage WHERE id=?",String.class,usage));
    }

    @Test void adjustmentReplayPreservesBalanceAndRejectsForeignActorAndChangedPayload() {
        var payload=new AdjustmentRequest(part,-2,"adjust-key-1","audit");
        var first=compensation.adjust(ORG,ACTOR,payload);
        assertFalse(first.replayed());
        assertEquals(8,balance());
        var replay=compensation.adjust(ORG,ACTOR,new AdjustmentRequest(part,-2,"adjust-key-1"," audit "));
        assertTrue(replay.replayed());
        assertEquals(first.movementId(),replay.movementId());
        assertThrows(OrgAccessDeniedException.class,()->compensation.adjust(ORG,6L,payload));
        assertThrows(PartNotFoundException.class,()->compensation.adjust(99L,ACTOR,payload));
        assertThrows(IdempotencyKeyReuseException.class,()->compensation.adjust(ORG,ACTOR,new AdjustmentRequest(part,-2,"adjust-key-1","different")));
        assertThrows(IdempotencyKeyReuseException.class,()->compensation.adjust(ORG,ACTOR,new AdjustmentRequest(part,-3,"adjust-key-1","audit")));
        assertThrows(InsufficientStockException.class,()->compensation.adjust(ORG,ACTOR,new AdjustmentRequest(part,-9,"adjust-key-2","excess")));
        assertEquals(8,balance());
        assertEquals(1,movements());
        assertEquals(0,usages());
        assertEquals(-2,db.queryForObject("SELECT quantity_delta FROM stock_movement WHERE movement_type='ADJUSTMENT'",Integer.class));
        assertEquals(ACTOR,db.queryForObject("SELECT created_by FROM stock_movement WHERE movement_type='ADJUSTMENT'",Long.class));
    }

    @Test void returnReplayAlsoRequiresActorOfReturnMovement() {
        when(workOrders.findWorkOrder(ORG,81L,new WorkOrderCaller(BEARER,30L)))
                .thenReturn(Optional.of(new WorkOrderInfo(81L,ORG,"IN_PROGRESS",ACTOR)));
        stock.use(technician,new UsageRequest(81L,part,3,"usage-return-2"),BEARER);
        long usage=db.queryForObject("SELECT id FROM part_usage WHERE organization_id=? AND operation_key=?",Long.class,ORG,"usage-return-2");
        // Legacy fixture: original usage actor differs from the recorded return actor.
        db.update("INSERT INTO stock_movement(organization_id,part_id,movement_type,quantity_delta,work_order_id,usage_id,operation_key,created_by,note) VALUES (?,?,'STOCK_RETURN',1,81,?,'legacy-return-1',6,'unused')",ORG,part,usage);
        db.update("UPDATE stock_balance SET quantity=quantity+1 WHERE part_id=?",part);
        assertThrows(OrgAccessDeniedException.class,()->compensation.returnUsage(technician,new ReturnRequest(usage,1,"legacy-return-1","unused")));
        assertEquals(8,balance());
        assertEquals(2,movements());
    }

    @Test void linkedReceiptCannotAttachWrongSkuOrInformationOnlyRequest() {
        long info=request(0,"STOCK","APPROVED");
        long newRequest=db.queryForObject("INSERT INTO part_request(organization_id,part_name,sku,quantity,request_type,status,requested_by) VALUES (20,'New part','OTHER',3,'STOCK','APPROVED',9) RETURNING id",Long.class);
        for(long id:List.of(info,newRequest)){
            assertThrows(PartRequestReceiptConflictException.class,()->stock.receive(ORG,ACTOR,new ReceiptRequest(part,2,"link-invalid-"+id,"delivery",id)));
            assertNull(db.queryForObject("SELECT received_movement_id FROM part_request WHERE id=?",Long.class,id));
        }
        assertEquals(10,balance());
        assertEquals(0,movements());
    }

    @Test void linkedNewPartRequiresMatchingSkuButAllowsActualDeliveredQuantity() {
        long id=db.queryForObject("INSERT INTO part_request(organization_id,part_name,sku,quantity,request_type,status,requested_by) VALUES (20,'Pump','sku',3,'STOCK','APPROVED',9) RETURNING id",Long.class);
        var payload=new ReceiptRequest(part,2,"link-matching-sku","delivery",id);
        var first=stock.receive(ORG,ACTOR,payload);
        assertEquals(12,balance());
        assertEquals(part,db.queryForObject("SELECT part_id FROM part_request WHERE id=?",Long.class,id));
        assertEquals(first.movementId(),db.queryForObject("SELECT received_movement_id FROM part_request WHERE id=?",Long.class,id));
        assertTrue(stock.receive(ORG,ACTOR,payload).replayed());
        assertEquals(1,movements());
    }
}
