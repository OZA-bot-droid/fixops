package com.fixops.workorder.booking.policy;

import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingMutationAuthorizationTest {
    private final MemberAuthorizationClient client=mock(MemberAuthorizationClient.class);
    private final ReportRepository reports=mock(ReportRepository.class);
    private final BookingAccessPolicy policy=new BookingAccessPolicy(reports,new MemberAuthorizationService(client));
    private final WorkOrder order=mock(WorkOrder.class);
    private final MaintenanceSchedule schedule=MaintenanceSchedule.builder().workOrderId(1L).technicianId(5L).requestedBy(5L).build();
    BookingMutationAuthorizationTest(){
        when(order.getId()).thenReturn(1L);when(order.getOrganizationId()).thenReturn(20L);
        when(order.getComplexId()).thenReturn(30L);when(order.getLocationId()).thenReturn(40L);
        when(order.getAssignedTo()).thenReturn(5L);when(order.getReportedBy()).thenReturn(5L);
    }
    private AuthorizationDecision tech(Long org,Long complex,Long location){
        return new AuthorizationDecision(5L,6L,org,MemberRole.TECHNICIAN,true,"PERSONAL",null,complex,location);
    }
    @Test void householdCanBookOwnUnitButNotOtherOccupancyOrCommonArea(){
        var report = com.fixops.workorder.report.domain.Report.builder()
            .reportedBy(5L).organizationId(20L).complexId(30L).locationId(40L)
            .reporterOccupancyVersion(2L).reporterHomeLocationId(40L).build();
        when(reports.findByWorkOrderId(1L)).thenReturn(java.util.Optional.of(report));
        when(order.getBookingOwnerRole()).thenReturn(com.fixops.workorder.workorder.domain.BookingOwnerRole.USER);
        var own = new AuthorizationDecision(5L,6L,20L,MemberRole.USER,true,"HOUSEHOLD",2L,30L,40L,40L);
        var stale = new AuthorizationDecision(5L,6L,20L,MemberRole.USER,true,"HOUSEHOLD",3L,30L,40L,40L);
        var common = new AuthorizationDecision(5L,6L,20L,MemberRole.USER,true,"HOUSEHOLD",2L,30L,40L,41L);
        when(client.checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_WRITE")).thenReturn(own,stale,common,own);
        assertEquals(5L,policy.requireCreateSchedule("Bearer test",order));
        assertThrows(BusinessException.class,()->policy.requireCreateSchedule("Bearer test",order));
        assertThrows(BusinessException.class,()->policy.requireCreateSchedule("Bearer test",order));
        when(order.getBookingOwnerRole()).thenReturn(com.fixops.workorder.workorder.domain.BookingOwnerRole.TECHNICIAN);
        assertThrows(BusinessException.class,()->policy.requireCreateSchedule("Bearer test",order));
    }
    @Test void completionUsesApprovalContractAndNeverLegacyFallback(){
        when(client.checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_APPROVE"))
            .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        assertThrows(BusinessException.class,()->policy.requireCompleteSchedule("Bearer test",order,schedule));
        verify(client).checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_APPROVE");verifyNoMoreInteractions(client);
    }
    @Test void completionRequiresBothCurrentAssignmentAndExactScope(){
        when(client.checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_APPROVE"))
            .thenReturn(tech(20L,30L,40L),tech(21L,30L,40L),tech(20L,31L,40L),tech(20L,30L,41L),tech(20L,30L,40L));
        assertEquals(5L,policy.requireCompleteSchedule("Bearer test",order,schedule));
        for(int i=0;i<3;i++)assertThrows(BusinessException.class,()->policy.requireCompleteSchedule("Bearer test",order,schedule));
        when(order.getAssignedTo()).thenReturn(9L);
        assertThrows(BusinessException.class,()->policy.requireCompleteSchedule("Bearer test",order,schedule));
    }
    @Test void formerTechnicianCannotCancelEvenIfAlsoRequesterOrCreator(){
        when(client.checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_WRITE")).thenReturn(tech(20L,30L,40L));
        assertEquals(5L,policy.requireCancelSchedule("Bearer test",order,schedule));
        when(order.getAssignedTo()).thenReturn(9L);
        assertThrows(BusinessException.class,()->policy.requireCancelSchedule("Bearer test",order,schedule));
        verify(client,times(2)).checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_WRITE");
        verifyNoMoreInteractions(client);
    }
    @Test void negotiationCannotUseFormerAssignmentOrUnsupportedOperation(){
        when(client.checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_APPROVE")).thenReturn(tech(20L,30L,40L));
        when(order.getAssignedTo()).thenReturn(9L);
        assertThrows(BusinessException.class,()->policy.requireNegotiationParticipant("Bearer test",order,schedule,"BOOKING_APPROVE"));
        assertThrows(BusinessException.class,()->policy.requireNegotiationParticipant("Bearer test",order,schedule,"BOOKING_READ"));
        verify(client).checkBookingOperation("Bearer test",20L,30L,40L,"BOOKING_APPROVE");verifyNoMoreInteractions(client);
    }
}
