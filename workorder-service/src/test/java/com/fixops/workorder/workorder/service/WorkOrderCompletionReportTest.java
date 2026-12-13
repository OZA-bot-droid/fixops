package com.fixops.workorder.workorder.service;

import com.fixops.workorder.booking.service.BookingLifecycleService;
import com.fixops.workorder.booking.service.WorkOrderBookingSummaryService;
import com.fixops.workorder.common.client.AssetClient;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.domain.WorkOrderCompletionReport;
import com.fixops.workorder.workorder.domain.WorkOrderStatus;
import com.fixops.workorder.workorder.dto.WorkOrderStatusDTO;
import com.fixops.workorder.workorder.dto.WorkOrderResponseDTO;
import com.fixops.workorder.workorder.policy.BookingOwnerPolicy;
import com.fixops.workorder.workorder.policy.WorkOrderAuthorization;
import com.fixops.workorder.workorder.repository.WorkOrderAssignmentHistoryRepository;
import com.fixops.workorder.workorder.repository.WorkOrderHistoryRepository;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.fixops.workorder.workorder.repository.WorkOrderCompletionReportRepository;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkOrderCompletionReportTest {
    private static final String TOKEN = "Bearer test";
    private final ReportRepository reports = mock(ReportRepository.class);
    private final WorkOrderRepository orders = mock(WorkOrderRepository.class);
    private final WorkOrderCompletionReportRepository completionReports = mock(WorkOrderCompletionReportRepository.class);
    private final WorkOrderHistoryRepository histories = mock(WorkOrderHistoryRepository.class);
    private final BookingLifecycleService booking = mock(BookingLifecycleService.class);
    private final WorkOrderAuthorization auth = mock(WorkOrderAuthorization.class);
    private final WorkOrderService service = new WorkOrderService(
            reports, orders, histories, mock(WorkOrderAssignmentHistoryRepository.class),
            booking, auth, mock(BookingOwnerPolicy.class), mock(WorkOrderBookingSummaryService.class),
            mock(AssetClient.class), mock(MemberAuthorizationClient.class), completionReports);

    private WorkOrder order() {
        return WorkOrder.builder().id(16L).organizationId(1L).complexId(2L).locationId(3L)
                .assignedTo(66L).status(WorkOrderStatus.IN_PROGRESS).version(1L).build();
    }

    private void allow(WorkOrder order) {
        when(orders.findByIdForUpdate(16L)).thenReturn(Optional.of(order));
        when(auth.requireStatusChange(TOKEN, order, WorkOrderStatus.COMPLETED))
                .thenReturn(new AuthorizationDecision(66L, 1L, 1L, MemberRole.TECHNICIAN, true));
    }

    @Test void completesAndRecordsResultWithAuthenticatedAuthor() {
        var order = order();
        var report = Report.builder().id(10L).workOrderId(16L).status(ReportStatus.IN_PROGRESS).build();
        allow(order);
        when(reports.findByWorkOrderIdForUpdate(16L)).thenReturn(Optional.of(report));

        var response = service.changeWorkOrderStatus(16L,
                new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, "  배관 균열  ", "  배관 교체 및 누수 점검 완료  "), TOKEN);

        assertEquals(WorkOrderStatus.COMPLETED, order.getStatus());
        assertEquals(ReportStatus.COMPLETED, report.getStatus());
        var captor = ArgumentCaptor.forClass(WorkOrderCompletionReport.class);
        verify(completionReports).save(captor.capture());
        var stored = captor.getValue();
        assertEquals(16L, stored.getWorkOrderId());
        assertEquals("배관 균열", stored.getFailureCause());
        assertEquals("배관 교체 및 누수 점검 완료", stored.getWorkContent());
        assertEquals(66L, stored.getReportedBy());
        assertNotNull(stored.getCompletedAt());
        assertEquals(stored.getFailureCause(), response.getCompletionReport().failureCause());
        assertEquals(stored.getWorkContent(), response.getCompletionReport().workContent());
        assertEquals(stored.getCompletedAt(), response.getCompletionReport().completedAt());
        assertNull(WorkOrderResponseDTO.fromEntity(order).getCompletionReport());

        var interaction = inOrder(booking, reports, completionReports, histories, orders);
        interaction.verify(booking).completeScheduleForWorkCompletion(order, 66L);
        interaction.verify(reports).findByWorkOrderIdForUpdate(16L);
        interaction.verify(completionReports).save(any());
        interaction.verify(histories).save(any());
        interaction.verify(orders).flush();
    }

    @Test void missingOrInvalidResultIsRejectedBeforeSideEffects() {
        for (String value : new String[]{null, "", "   \n", "x".repeat(2001)}) {
            for (var dto : new WorkOrderStatusDTO[]{
                    new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, value, "작업"),
                    new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, "원인", value)}) {
                var exception = assertThrows(BusinessException.class,
                        () -> service.changeWorkOrderStatus(16L, dto, TOKEN));
                assertEquals(ErrorCode.INVALID_INPUT, exception.getErrorCode());
            }
        }
        verifyNoInteractions(orders, booking, reports, histories, completionReports);
    }

    @Test void otherStatusCannotCarryCompletionReport() {
        for (var dto : new WorkOrderStatusDTO[]{
                new WorkOrderStatusDTO(WorkOrderStatus.IN_PROGRESS, 1L, "원인", null),
                new WorkOrderStatusDTO(WorkOrderStatus.IN_PROGRESS, 1L, null, "작업")}) {
            assertEquals(ErrorCode.INVALID_INPUT, assertThrows(BusinessException.class,
                    () -> service.changeWorkOrderStatus(16L, dto, TOKEN)).getErrorCode());
        }
        verifyNoInteractions(orders, booking, reports, histories, completionReports);
    }

    @Test void existingTwoArgumentStartRequestStillAccepted() {
        var order = WorkOrder.builder().id(16L).assignedTo(66L)
                .status(WorkOrderStatus.ASSIGNED).version(1L).build();
        when(orders.findByIdForUpdate(16L)).thenReturn(Optional.of(order));
        when(auth.requireStatusChange(TOKEN, order, WorkOrderStatus.IN_PROGRESS))
                .thenReturn(new AuthorizationDecision(66L, 1L, 1L, MemberRole.TECHNICIAN, true));
        when(reports.findByWorkOrderIdForUpdate(16L)).thenReturn(Optional.empty());

        var response = service.changeWorkOrderStatus(16L,
                new WorkOrderStatusDTO(WorkOrderStatus.IN_PROGRESS, 1L), TOKEN);
        assertEquals(WorkOrderStatus.IN_PROGRESS, response.getStatus());
        assertNull(response.getCompletionReport());
        verify(booking).validateScheduleForWorkStart(order);
        verifyNoInteractions(completionReports);
    }

    @Test void bookingFailureDoesNotWriteResult() {
        var order = order();
        allow(order);
        doThrow(new BusinessException(ErrorCode.INVALID_STATE_TRANSITION))
                .when(booking).completeScheduleForWorkCompletion(order, 66L);
        assertThrows(BusinessException.class, () -> service.changeWorkOrderStatus(16L,
                new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, "원인", "완료"), TOKEN));
        assertEquals(WorkOrderStatus.IN_PROGRESS, order.getStatus());
        verifyNoInteractions(reports, histories, completionReports);
    }

    @Test void staleVersionDoesNotWriteResult() {
        var order = order();
        allow(order);
        assertEquals(ErrorCode.RESOURCE_VERSION_CONFLICT, assertThrows(BusinessException.class,
                () -> service.changeWorkOrderStatus(16L,
                        new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 0L, "원인", "완료"), TOKEN)).getErrorCode());
        verifyNoInteractions(booking, reports, histories, completionReports);
    }

    @Test void deniedUserDoesNotWriteResult() {
        var order = order();
        when(orders.findByIdForUpdate(16L)).thenReturn(Optional.of(order));
        when(auth.requireStatusChange(TOKEN, order, WorkOrderStatus.COMPLETED))
                .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        assertEquals(ErrorCode.ORG_ACCESS_DENIED, assertThrows(BusinessException.class,
                () -> service.changeWorkOrderStatus(16L,
                        new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, "원인", "완료"), TOKEN)).getErrorCode());
        verifyNoInteractions(booking, reports, histories, completionReports);
    }

    @Test void authorizedWorkOrderDetailReturnsInternalReport() {
        var order = order();
        order.changeStatus(WorkOrderStatus.COMPLETED);
        when(orders.findById(16L)).thenReturn(Optional.of(order));
        when(auth.requireReadOperation(TOKEN, order))
                .thenReturn(new AuthorizationDecision(66L, 1L, 1L, MemberRole.TECHNICIAN, true));
        when(booking.getWorkStartDecision(order))
                .thenReturn(new BookingLifecycleService.WorkStartDecision(false, null));
        when(completionReports.findByWorkOrderId(16L)).thenReturn(Optional.of(
                new WorkOrderCompletionReport(16L, "배관 균열", "배관 교체", 66L, java.time.Instant.now())));
        var response = service.getWorkOrder(16L, TOKEN);
        assertEquals("배관 균열", response.getCompletionReport().failureCause());
        assertEquals("배관 교체", response.getCompletionReport().workContent());
        verify(auth).requireReadOperation(TOKEN, order);
        verify(completionReports).findByWorkOrderId(16L);
    }

    @Test void deniedDetailNeverReturnsInternalReport() {
        var order = order();
        order.changeStatus(WorkOrderStatus.COMPLETED);
        when(orders.findById(16L)).thenReturn(Optional.of(order));
        when(auth.requireReadOperation(TOKEN, order))
                .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        assertEquals(ErrorCode.ORG_ACCESS_DENIED, assertThrows(BusinessException.class,
                () -> service.getWorkOrder(16L, TOKEN)).getErrorCode());
        verifyNoInteractions(booking, completionReports);
    }

    @Test void legacyCompletedOrderHasNoInventedReport() {
        var order = order();
        order.changeStatus(WorkOrderStatus.COMPLETED);
        when(orders.findById(16L)).thenReturn(Optional.of(order));
        when(booking.getWorkStartDecision(order))
                .thenReturn(new BookingLifecycleService.WorkStartDecision(false, null));
        when(completionReports.findByWorkOrderId(16L)).thenReturn(Optional.empty());
        assertNull(service.getWorkOrder(16L, TOKEN).getCompletionReport());
    }

    @Test void activeWorkOrderDoesNotLoadCompletionReport() {
        var order = order();
        when(orders.findById(16L)).thenReturn(Optional.of(order));
        when(booking.getWorkStartDecision(order))
                .thenReturn(new BookingLifecycleService.WorkStartDecision(false, null));
        assertNull(service.getWorkOrder(16L, TOKEN).getCompletionReport());
        verifyNoInteractions(completionReports);
    }

    @Test void completedOrderCannotBeOverwritten() {
        var order = order();
        order.changeStatus(WorkOrderStatus.COMPLETED);
        allow(order);
        assertEquals(ErrorCode.INVALID_STATE_TRANSITION, assertThrows(BusinessException.class,
                () -> service.changeWorkOrderStatus(16L,
                        new WorkOrderStatusDTO(WorkOrderStatus.COMPLETED, 1L, "변경 원인", "변경 내용"), TOKEN)).getErrorCode());
        assertEquals(WorkOrderStatus.COMPLETED, order.getStatus());
        verifyNoInteractions(booking, reports, histories, completionReports);
    }
}
