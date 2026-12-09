package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiWorkOrderReadCheckControllerTest {
    private static final String KEY="a".repeat(48), TOKEN="Bearer fixture";
    private final WorkOrderRepository orders=mock(WorkOrderRepository.class);
    private final MemberAuthorizationClient member=mock(MemberAuthorizationClient.class);
    private final AiWorkOrderReadCheckController controller=new AiWorkOrderReadCheckController(orders,member,KEY);
    private final AiWorkOrderReadCheckController.Scope scope=new AiWorkOrderReadCheckController.Scope(20L,30L,List.of(81L,82L));
    private WorkOrder row(long id,long org,Long complex,Long assigned){
        return WorkOrder.builder().id(id).organizationId(org).complexId(complex).assignedTo(assigned).build();
    }
    private void decision(MemberRole role){
        when(member.checkWorkOrderOperation(TOKEN,20L,30L,"WORKORDER_READ"))
            .thenReturn(new AuthorizationDecision(5L,9L,20L,role,true,"PERSONAL",null,30L,null));
    }
    private void rows(WorkOrder... rows){
        when(orders.findByOrganizationIdAndComplexIdAndIdIn(20L,30L,List.of(81L,82L))).thenReturn(List.of(rows));
    }
    private void denied(){
        assertEquals(ErrorCode.ORG_ACCESS_DENIED,assertThrows(BusinessException.class,
            ()->controller.check(TOKEN,"ai",KEY,scope)).getErrorCode());
    }
    @Test void adminBatchAndNoStore(){
        decision(MemberRole.ADMIN);rows(row(81,20,30L,6L),row(82,20,30L,null));
        var response=controller.check(TOKEN,"ai",KEY,scope);
        assertEquals(200,response.getStatusCode().value());
        assertEquals("no-store",response.getHeaders().getCacheControl());
        verify(member).checkWorkOrderOperation(TOKEN,20L,30L,"WORKORDER_READ");
        verify(orders).findByOrganizationIdAndComplexIdAndIdIn(20L,30L,List.of(81L,82L));
    }
    @Test void technicianReassignmentDeniesEntireBatch(){
        decision(MemberRole.TECHNICIAN);rows(row(81,20,30L,5L),row(82,20,30L,5L));
        assertEquals(200,controller.check(TOKEN,"ai",KEY,scope).getStatusCode().value());
        rows(row(81,20,30L,5L),row(82,20,30L,6L));denied();
    }
    @Test void missingForeignAndDuplicateRowsDenied(){
        decision(MemberRole.ADMIN);
        rows(row(81,20,30L,5L));denied();
        rows(row(81,20,30L,5L),row(82,21,30L,5L));denied();
        rows(row(81,20,30L,5L),row(82,20,31L,5L));denied();
        rows(row(81,20,30L,5L),row(81,20,30L,5L));denied();
    }
    @Test void invalidCredentialAndBatchNeverQuery(){
        assertThrows(BusinessException.class,()->controller.check(TOKEN,"inventory",KEY,scope));
        assertThrows(BusinessException.class,()->controller.check(TOKEN,"ai","wrong",scope));
        for(var ids:List.of(List.<Long>of(),List.of(81L,81L),List.of(0L),java.util.stream.LongStream.rangeClosed(1,101).boxed().toList()))
            assertThrows(BusinessException.class,()->controller.check(TOKEN,"ai",KEY,new AiWorkOrderReadCheckController.Scope(20L,30L,ids)));
        verifyNoInteractions(member,orders);
    }
    @Test void memberOutageNeverQueriesWorkOrders(){
        when(member.checkWorkOrderOperation(TOKEN,20L,30L,"WORKORDER_READ")).thenThrow(new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE));
        assertEquals(ErrorCode.DEPENDENCY_UNAVAILABLE,assertThrows(BusinessException.class,()->controller.check(TOKEN,"ai",KEY,scope)).getErrorCode());
        verifyNoInteractions(orders);
    }
}
