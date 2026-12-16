package com.fixops.workorder.notification;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationLegacyNamesControllerTest {
    final ReportRepository reports=mock(ReportRepository.class);
    final WorkOrderRepository orders=mock(WorkOrderRepository.class);
    final MemberAuthorizationService auth=mock(MemberAuthorizationService.class);
    final String key="x".repeat(48),bearer="Bearer fixture";
    final NotificationLegacyNamesController controller=new NotificationLegacyNamesController(reports,orders,auth,key);
    final NotificationLegacyNamesController.Item reportItem=new NotificationLegacyNamesController.Item("WORK_ORDER_REPORTED",11L);
    final NotificationLegacyNamesController.Item workItem=new NotificationLegacyNamesController.Item("WORK_ORDER_ASSIGNED",12L);
    final NotificationLegacyNamesController.Check request=new NotificationLegacyNamesController.Check(1L,2L,3L,List.of(reportItem,workItem));
    private AuthorizationDecision decision(MemberRole role){return new AuthorizationDecision(1L,7L,2L,role,true,"PERSONAL",null,3L,null,null);}
    @Test void rejectsBadKeyBeforeReading(){
        assertThrows(ResponseStatusException.class,()->controller.read(bearer,"wrong",request));verifyNoInteractions(reports,orders,auth);
    }
    @Test void reportAndAssignmentAreTypedAndScopeBound(){
        var report=Report.builder().id(11L).organizationId(2L).complexId(3L).locationId(4L).reportedBy(9L).status(ReportStatus.REPORTED).title("조명").build();
        var order=WorkOrder.builder().id(12L).organizationId(2L).complexId(3L).locationId(4L).assignedTo(1L).title("펌프").build();
        when(reports.findAllById(List.of(11L))).thenReturn(List.of(report));when(orders.findAllById(List.of(12L))).thenReturn(List.of(order));
        when(auth.requireReportOperation(bearer,2L,3L,"REPORT_READ")).thenReturn(decision(MemberRole.TECHNICIAN));
        when(auth.requireWorkOrderOperation(bearer,2L,3L,"WORKORDER_READ")).thenReturn(decision(MemberRole.TECHNICIAN));
        var names=controller.read(bearer,key,request).getBody().names();
        assertEquals(List.of(new NotificationLegacyNamesController.NamedItem("WORK_ORDER_REPORTED",11L,"조명"),new NotificationLegacyNamesController.NamedItem("WORK_ORDER_ASSIGNED",12L,"펌프")),names);
        when(orders.findAllById(List.of(12L))).thenReturn(List.of(WorkOrder.builder().id(12L).organizationId(99L).complexId(3L).assignedTo(1L).title("다른 조직").build()));
        assertEquals(1,controller.read(bearer,key,request).getBody().names().size());
    }
    @Test void ownerMustMatchOccupancyAndHome(){
        var report=Report.builder().id(11L).organizationId(2L).complexId(3L).locationId(4L).reportedBy(1L).reporterOccupancyVersion(5L).reporterHomeLocationId(4L).title("세대 신고").build();
        when(reports.findAllById(List.of(11L))).thenReturn(List.of(report));
        when(auth.requireReportOperation(bearer,2L,3L,"REPORT_READ")).thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        when(auth.requireMember(bearer,2L,3L,4L)).thenReturn(new AuthorizationDecision(1L,7L,2L,MemberRole.USER,true,"HOUSEHOLD",6L,3L,4L,4L));
        var onlyReport=new NotificationLegacyNamesController.Check(1L,2L,3L,List.of(reportItem));
        assertTrue(controller.read(bearer,key,onlyReport).getBody().names().isEmpty());
        when(auth.requireMember(bearer,2L,3L,4L)).thenReturn(new AuthorizationDecision(1L,7L,2L,MemberRole.USER,true,"HOUSEHOLD",5L,3L,4L,4L));
        assertEquals("세대 신고",controller.read(bearer,key,onlyReport).getBody().names().getFirst().resourceName());
    }
}
