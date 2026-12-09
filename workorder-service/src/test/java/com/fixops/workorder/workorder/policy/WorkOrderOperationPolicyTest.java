package com.fixops.workorder.workorder.policy;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkOrderOperationPolicyTest {
    final MemberAuthorizationService member=mock(MemberAuthorizationService.class);
    final WorkOrderAuthorization policy=new WorkOrderAuthorization(member);
    final WorkOrder order=mock(WorkOrder.class);
    AuthorizationDecision tech(){return new AuthorizationDecision(5L,6L,20L,MemberRole.TECHNICIAN,true);}
    @Test void createRoutesByReportPresence(){
        policy.requireCreateOperation("token",20L,30L,false);
        policy.requireCreateOperation("token",20L,30L,true);
        verify(member).requireWorkOrderOperation("token",20L,30L,"WORKORDER_CREATE");
        verify(member).requireWorkOrderOperation("token",20L,30L,"WORKORDER_CREATE_FROM_REPORT");
    }
    @Test void technicianOnlyReadsAssignedWork(){
        when(order.getOrganizationId()).thenReturn(20L);
        when(order.getComplexId()).thenReturn(30L);
        when(member.requireWorkOrderOperation("token",20L,30L,"WORKORDER_READ")).thenReturn(tech());
        when(order.getAssignedTo()).thenReturn(8L,5L);
        assertThrows(BusinessException.class,()->policy.requireReadOperation("token",order));
        assertEquals(5L,policy.requireReadOperation("token",order).memberId());
    }
    @Test void adminListRejectsTechnicianEvenIfClientReturnsOne(){
        when(member.requireWorkOrderOperation("token",20L,30L,"WORKORDER_ADMIN_READ")).thenReturn(tech());
        assertThrows(BusinessException.class,()->policy.requireAdminRead("token",20L,30L));
    }
    @Test void statusChangeUsesOperationAndAssignedTechnician(){
        when(order.getOrganizationId()).thenReturn(20L);
        when(order.getComplexId()).thenReturn(30L);
        when(order.getAssignedTo()).thenReturn(5L);
        when(member.requireWorkOrderOperation("token",20L,30L,"WORKORDER_START")).thenReturn(tech());
        assertEquals(5L,policy.requireStatusChange("token",order,WorkOrderStatus.IN_PROGRESS).memberId());
        verify(member).requireWorkOrderOperation("token",20L,30L,"WORKORDER_START");
        verifyNoMoreInteractions(member);
    }
    @Test void completionRequiresAssignedTechnician(){
        when(order.getOrganizationId()).thenReturn(20L);
        when(order.getComplexId()).thenReturn(30L);
        when(order.getAssignedTo()).thenReturn(8L,5L);
        when(member.requireWorkOrderOperation("token",20L,30L,"WORKORDER_COMPLETE")).thenReturn(tech());
        assertThrows(BusinessException.class,()->policy.requireStatusChange("token",order,WorkOrderStatus.COMPLETED));
        assertEquals(5L,policy.requireStatusChange("token",order,WorkOrderStatus.COMPLETED).memberId());
    }
    @Test void technicianCannotCancelEvenIfClientReturnsOne(){
        when(order.getOrganizationId()).thenReturn(20L);
        when(order.getComplexId()).thenReturn(30L);
        when(member.requireWorkOrderOperation("token",20L,30L,"WORKORDER_ADMIN_STATUS")).thenReturn(tech());
        assertThrows(BusinessException.class,()->policy.requireStatusChange("token",order,WorkOrderStatus.CANCELLED));
    }
    @Test void assignmentCannotBePerformedThroughStatus(){
        assertThrows(BusinessException.class,()->policy.requireStatusChange("token",order,WorkOrderStatus.ASSIGNED));
        verifyNoInteractions(member);
    }
}
