package com.fixops.workorder.workorder.controller;

import com.fixops.workorder.booking.policy.BookingAccessPolicy;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiBookingAvailabilityCheckControllerTest {
    private static final String KEY="a".repeat(48), TOKEN="Bearer fixture";
    private final WorkOrderRepository orders=mock(WorkOrderRepository.class);
    private final MemberAuthorizationService member=mock(MemberAuthorizationService.class);
    private final BookingAccessPolicy policy=new BookingAccessPolicy(mock(ReportRepository.class),member);
    private final AiBookingAvailabilityCheckController controller=new AiBookingAvailabilityCheckController(orders,policy,KEY);
    private final AiBookingAvailabilityCheckController.Scope scope=new AiBookingAvailabilityCheckController.Scope(20L,30L,List.of(81L));
    private final Set<MemberRole> roles=Set.of(MemberRole.ADMIN,MemberRole.USER,MemberRole.TECHNICIAN);
    private WorkOrder row(long org,Long complex,BookingOwnerRole owner,Long assigned){
        return WorkOrder.builder().id(81L).organizationId(org).complexId(complex).locationId(40L)
            .bookingOwnerRole(owner).reportedBy(5L).assignedTo(assigned).build();
    }
    private void rows(WorkOrder row){
        when(orders.findByOrganizationIdAndComplexIdAndIdIn(20L,30L,List.of(81L))).thenReturn(List.of(row));
    }
    private void role(MemberRole role){
        when(member.requireBookingOperation(TOKEN,20L,30L,40L,"BOOKING_WRITE",roles))
            .thenReturn(new AuthorizationDecision(5L,9L,20L,role,true,"PERSONAL",null,30L,40L));
    }
    private void denied(){
        assertEquals(ErrorCode.ORG_ACCESS_DENIED,assertThrows(BusinessException.class,
            ()->controller.check(TOKEN,"ai",KEY,scope)).getErrorCode());
    }
    @Test void technicianReassignmentAndRoleChange(){
        role(MemberRole.TECHNICIAN); rows(row(20,30L,BookingOwnerRole.TECHNICIAN,5L));
        assertEquals(200,controller.check(TOKEN,"ai",KEY,scope).getStatusCode().value());
        rows(row(20,30L,BookingOwnerRole.TECHNICIAN,6L));denied();
        rows(row(20,30L,BookingOwnerRole.TECHNICIAN,5L));role(MemberRole.ADMIN);denied();
    }
    @Test void adminPermissionRevocation(){
        role(MemberRole.ADMIN);rows(row(20,30L,BookingOwnerRole.ADMIN,6L));
        assertEquals("no-store",controller.check(TOKEN,"ai",KEY,scope).getHeaders().getCacheControl());
        when(member.requireBookingOperation(TOKEN,20L,30L,40L,"BOOKING_WRITE",roles))
            .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        denied();
    }
    @Test void forgedScopeAndCredentialNeverCallMember(){
        rows(row(21,30L,BookingOwnerRole.ADMIN,6L));denied();
        rows(row(20,31L,BookingOwnerRole.ADMIN,6L));denied();
        assertThrows(BusinessException.class,()->controller.check(TOKEN,"mcp",KEY,scope));
        verifyNoInteractions(member);
    }
}
