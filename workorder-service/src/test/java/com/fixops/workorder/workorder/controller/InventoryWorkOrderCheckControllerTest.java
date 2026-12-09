package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import java.util.Optional;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryWorkOrderCheckControllerTest {
    @Test void wrongServiceCredentialNeverQueriesMemberOrOrders() {
        var orders = mock(WorkOrderRepository.class);
        var member = mock(MemberAuthorizationClient.class);
        var controller = new InventoryWorkOrderCheckController(orders, member, "x".repeat(48));
        assertThrows(BusinessException.class, () -> controller.check(1L,"Bearer test","inventory","wrong",
            new InventoryWorkOrderCheckController.Scope(20L,30L)));
        assertThrows(BusinessException.class, () -> controller.check(1L,"Bearer test","mcp","x".repeat(48),
            new InventoryWorkOrderCheckController.Scope(20L,30L)));
        verifyNoInteractions(orders,member);
    }

    private static final String KEY="x".repeat(48);
    private static final String TOKEN="Bearer test";
    private final WorkOrderRepository orders=mock(WorkOrderRepository.class);
    private final MemberAuthorizationClient member=mock(MemberAuthorizationClient.class);
    private final InventoryWorkOrderCheckController controller=new InventoryWorkOrderCheckController(orders,member,KEY);
    private final InventoryWorkOrderCheckController.Scope scope=new InventoryWorkOrderCheckController.Scope(20L,30L);

    private void decision(MemberRole role) {
        when(member.checkInventoryUsage(TOKEN,20L,30L)).thenReturn(new AuthorizationDecision(5L,9L,20L,role,true,"PERSONAL",null,30L,null));
    }
    private void order(long org,long complex,long assigned) {
        when(orders.findById(81L)).thenReturn(Optional.of(WorkOrder.builder().id(81L)
                .organizationId(org).complexId(complex).assignedTo(assigned)
                .status(WorkOrderStatus.ASSIGNED).build()));
    }
    private void denied(ErrorCode code) {
        assertEquals(code,assertThrows(BusinessException.class,()->controller.check(81L,TOKEN,"inventory",KEY,scope)).getErrorCode());
    }
    @Test void stockAuthorizedAdminDoesNotNeedPublicReadPermission() {
        decision(MemberRole.ADMIN);
        order(20,30,6);
        var result=controller.check(81L,TOKEN,"inventory",KEY,scope);
        assertEquals(200,result.getStatusCode().value());
        assertEquals("no-store",result.getHeaders().getCacheControl());
        verify(member).checkInventoryUsage(TOKEN,20L,30L);
        verifyNoMoreInteractions(member);
    }
    @Test void assignedTechnicianAllowedButOtherTechnicianDenied() {
        decision(MemberRole.TECHNICIAN);
        order(20,30,5);
        assertEquals(200,controller.check(81L,TOKEN,"inventory",KEY,scope).getStatusCode().value());
        order(20,30,6);
        denied(ErrorCode.ORG_ACCESS_DENIED);
    }
    @Test void rejectsOtherOrganizationAndComplex() {
        decision(MemberRole.ADMIN);
        order(21,30,5);
        denied(ErrorCode.RESOURCE_NOT_FOUND);
        order(20,31,5);
        denied(ErrorCode.RESOURCE_NOT_FOUND);
    }
    @Test void memberFailurePreventsOrderLookup() {
        when(member.checkInventoryUsage(TOKEN,20L,30L)).thenThrow(new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE));
        denied(ErrorCode.DEPENDENCY_UNAVAILABLE);
        verifyNoInteractions(orders);
    }
}
