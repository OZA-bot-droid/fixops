package com.fixops.workorder.booking.controller;

import com.fixops.workorder.booking.config.BookingProperties;
import com.fixops.workorder.booking.domain.BookingIdempotency;
import com.fixops.workorder.booking.domain.MaintenanceSchedule;
import com.fixops.workorder.booking.holiday.service.HolidayCalendarService;
import com.fixops.workorder.booking.policy.*;
import com.fixops.workorder.booking.repository.*;
import com.fixops.workorder.booking.service.*;
import com.fixops.workorder.booking.util.BookingRequestHashGenerator;
import com.fixops.workorder.common.response.GlobalExceptionHandler;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.policy.ReportAuthorization;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fixops.workorder.grpc.security.BookingConfirmationVerifier;

/** Direct MVC ingress plus real outbound HTTP; no gateway or mocked authorization client. */
class BookingHttpAuthorizationTest {
    private static final String KEY = "w".repeat(48);
    private static final String TOKEN = "Bearer fixture-token";
    private static final String CONTRACT = "/internal/authorization/booking-operation/check";
    private static final String REQUEST_KEY = "fixture-replay-key";
    private final AtomicInteger memberStatus = new AtomicInteger(200);
    private final AtomicReference<String> memberBody = new AtomicReference<>();
    private final ConcurrentLinkedQueue<Call> calls = new ConcurrentLinkedQueue<>();
    private HttpServer server;
    private String memberUrl;

    private record Call(String method, String path, String bearer, String service, String key, String body) {}

    @BeforeEach void startMemberFixture() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // Catch every path, including accidental fallback to legacy authorization.
        server.createContext("/", exchange -> {
            try {
                var headers = exchange.getRequestHeaders();
                var call = new Call(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    headers.getFirst("Authorization"), headers.getFirst("X-FixOps-Service"),
                    headers.getFirst("X-FixOps-Service-Key"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                calls.add(call);
                int status = memberStatus.get();
                if (!CONTRACT.equals(call.path())) status = 500;
                else if (!TOKEN.equals(call.bearer())) status = 401;
                else if (!KEY.equals(call.key()) || !"workorder".equals(call.service())) status = 403;
                String body = status == 200 ? memberBody.get() : "{\"success\":false}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        allow("BOOKING_STAFF_READ");
        server.start();
        memberUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach void stopMemberFixture() { if (server != null) server.stop(0); }

    private String allowed(String operation) {
        return """
            {"success":true,"data":{"memberId":5,"membershipId":6,"organizationId":20,
            "complexId":30,"locationId":40,"organizationKind":"BUILDING","role":"TECHNICIAN",
            "allowed":true,"accountType":"PERSONAL","operation":"%s"}}
            """.formatted(operation);
    }
    private void allow(String operation) { memberStatus.set(200); memberBody.set(allowed(operation)); }

    private void expectCall(String operation, String bearer) {
        Call call = calls.poll();
        assertNotNull(call, "Member authorization must be called on every request");
        assertEquals("POST", call.method());
        assertEquals(CONTRACT, call.path());
        assertEquals(bearer, call.bearer());
        assertEquals("workorder", call.service());
        assertEquals(KEY, call.key());
        String body = call.body().replaceAll("\\s", "");
        assertTrue(body.contains("\"organizationId\":20"), body);
        assertTrue(body.contains("\"complexId\":30"), body);
        assertTrue(body.contains("\"locationId\":40"), body);
        assertTrue(body.contains("\"operation\":\"" + operation + "\""), body);
        assertTrue(calls.isEmpty(), "No secondary/legacy authorization call permitted");
    }

    /** Each node has its own MVC, client, policy and service objects. Persistence is mocked. */
    private final class Node {
        final WorkOrderRepository orders = mock(WorkOrderRepository.class);
        final MaintenanceScheduleRepository schedules = mock(MaintenanceScheduleRepository.class);
        final ScheduleProposalRepository proposals = mock(ScheduleProposalRepository.class);
        final ReportRepository reports = mock(ReportRepository.class);
        final BookingIdempotencyRepository idempotency = mock(BookingIdempotencyRepository.class);
        final WorkOrder order = mock(WorkOrder.class);
        final MaintenanceSchedule schedule = MaintenanceSchedule.builder().workOrderId(1L)
            .technicianId(5L).requestedBy(5L).build();
        final BookingRequestHashGenerator hashes = new BookingRequestHashGenerator();
        final MockMvc mvc;

        Node() {
            when(order.getId()).thenReturn(1L);
            when(order.getOrganizationId()).thenReturn(20L);
            when(order.getComplexId()).thenReturn(30L);
            when(order.getLocationId()).thenReturn(40L);
            when(order.getAssignedTo()).thenReturn(5L);
            when(order.getReportedBy()).thenReturn(5L);
            when(orders.findById(1L)).thenReturn(Optional.of(order));
            when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
            when(schedules.findWorkOrderIdByScheduleId(2L)).thenReturn(Optional.of(1L));
            when(schedules.findByIdForUpdate(2L)).thenReturn(Optional.of(schedule));
            when(schedules.findByWorkOrderIdOrderByCreatedAtDescIdDesc(1L)).thenReturn(List.of());
            var auth = new MemberAuthorizationService(new MemberAuthorizationClient(memberUrl, KEY));
            var policy = new BookingAccessPolicy(reports, auth);
            var clock = Clock.systemUTC();
            var query = new ScheduleQueryService(
                    schedules,
                    proposals,
                    orders,
                    reports,
                    policy,
                    clock,
                    auth,
                    mock(ReportAuthorization.class),
                    mock(BookingProperties.class),
                    mock(ReportBookingDisplayPolicy.class),
                    mock(MemberAuthorizationClient.class)
            );
            var mutation = new MaintenanceScheduleService(
                    schedules,
                    proposals,
                    orders,
                    new BookingIdempotencyService(idempotency),
                    new BookingLockService(orders, schedules, proposals),
                    hashes,
                    mock(BookingDeadlinePolicy.class),
                    policy,
                    JsonMapper.builder().build(),
                    clock,
                    mock(BookingConfirmationVerifier.class)
            );
            mvc = MockMvcBuilders.standaloneSetup(new WorkOrderBookingController(query),
                    new MaintenanceScheduleController(mutation, query, mock(AvailabilityService.class),
                        mock(HolidayCalendarService.class)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
            clearInvocations(orders, schedules, proposals, reports, idempotency);
        }

        ResultActions read(String bearer) throws Exception {
            var request = get("/work-orders/1/schedules");
            if (bearer != null) request.header("Authorization", bearer);
            // Client-supplied service headers must not authenticate a direct caller.
            request.header("X-FixOps-Service", "workorder").header("X-FixOps-Service-Key", "forged-key");
            return mvc.perform(request);
        }
        ResultActions complete(String bearer) throws Exception {
            var request = post("/schedules/2/complete").header("Idempotency-Key", REQUEST_KEY);
            if (bearer != null) request.header("Authorization", bearer);
            return mvc.perform(request);
        }
        ResultActions cancel() throws Exception {
            return mvc.perform(post("/schedules/2/cancel").header("Authorization", TOKEN)
                .header("Idempotency-Key", REQUEST_KEY).contentType("application/json")
                .content("{\"reason\":\"fixture\"}"));
        }
        void existingCompletionResponse() {
            var saved = mock(BookingIdempotency.class);
            when(saved.getWorkOrderId()).thenReturn(1L);
            when(saved.getRequestHash()).thenReturn(hashes.generateCompleteHash(2L));
            when(saved.hasResponse()).thenReturn(true);
            when(saved.getResponseStatus()).thenReturn(200);
            when(saved.getResponseBody()).thenReturn("{\"success\":true}");
            when(idempotency.findByOrganizationIdAndActorIdAndOperationAndRequestKey(20L,5L,
                BookingIdempotencyService.COMPLETE_SCHEDULE, REQUEST_KEY)).thenReturn(Optional.of(saved));
            clearInvocations(idempotency);
        }
        void noMutation() {
            verifyNoInteractions(idempotency, proposals);
            verify(schedules, never()).flush();
            verify(orders, never()).flush();
            assertEquals(com.fixops.workorder.booking.domain.MaintenanceScheduleStatus.PENDING, schedule.getStatus());
        }
    }

    @Test void directReadRejectsMissingAndInvalidBearerBeforeBookingDataAccess() throws Exception {
        Node node = new Node();
        for (String bearer : new String[]{null, "Basic forged", "Bearer "}) {
            node.read(bearer).andExpect(status().isUnauthorized());
            assertTrue(calls.isEmpty());
        }
        // Invalid JWT is rejected by the Member fixture, not decoded by WorkOrder.
        node.read("Bearer forged-jwt").andExpect(status().isUnauthorized());
        expectCall("BOOKING_STAFF_READ", "Bearer forged-jwt");
        verify(node.schedules, never()).findByWorkOrderIdOrderByCreatedAtDescIdDesc(1L);
        node.noMutation();
        node.read(TOKEN).andExpect(status().isOk());
        expectCall("BOOKING_STAFF_READ", TOKEN);
        verify(node.schedules).findByWorkOrderIdOrderByCreatedAtDescIdDesc(1L);
    }

    @Test void mutationRejectsWrongContractScopeAndFormerAssigneeBeforeReplay() throws Exception {
        Node node = new Node();
        for (String payload : List.of(allowed("BOOKING_WRITE"),
                allowed("BOOKING_APPROVE").replace("\"organizationId\":20", "\"organizationId\":21"),
                allowed("BOOKING_APPROVE").replace("\"complexId\":30", "\"complexId\":31"),
                allowed("BOOKING_APPROVE").replace("\"locationId\":40", "\"locationId\":41"),
                allowed("BOOKING_APPROVE").replace("\"allowed\":true", "\"allowed\":false"))) {
            memberBody.set(payload);
            node.complete(TOKEN).andExpect(status().isForbidden());
            expectCall("BOOKING_APPROVE", TOKEN);
        }
        when(node.order.getAssignedTo()).thenReturn(9L);
        allow("BOOKING_APPROVE");
        node.complete(TOKEN).andExpect(status().isForbidden());
        expectCall("BOOKING_APPROVE", TOKEN);
        allow("BOOKING_WRITE");
        node.cancel().andExpect(status().isForbidden());
        expectCall("BOOKING_WRITE", TOKEN);
        node.noMutation();
    }

    @Test void twoIndependentNodesRecheckRevocationBeforeIdempotentReplay() throws Exception {
        Node first = new Node(), second = new Node();
        first.existingCompletionResponse(); second.existingCompletionResponse();
        allow("BOOKING_APPROVE");
        first.complete(TOKEN).andExpect(status().isOk()); expectCall("BOOKING_APPROVE", TOKEN);
        second.complete(TOKEN).andExpect(status().isOk()); expectCall("BOOKING_APPROVE", TOKEN);
        verify(first.idempotency).findByOrganizationIdAndActorIdAndOperationAndRequestKey(20L,5L,
            BookingIdempotencyService.COMPLETE_SCHEDULE, REQUEST_KEY);
        verify(second.idempotency).findByOrganizationIdAndActorIdAndOperationAndRequestKey(20L,5L,
            BookingIdempotencyService.COMPLETE_SCHEDULE, REQUEST_KEY);
        clearInvocations(first.idempotency, second.idempotency);
        for (int revokedStatus : new int[]{403, 401}) {
            memberStatus.set(revokedStatus);
            first.complete(TOKEN).andExpect(status().is(revokedStatus)); expectCall("BOOKING_APPROVE", TOKEN);
            second.complete(TOKEN).andExpect(status().is(revokedStatus)); expectCall("BOOKING_APPROVE", TOKEN);
        }
        first.noMutation(); second.noMutation();
    }

    @Test void memberFailureAndMalformedResponseFailClosedWithoutLegacyFallback() throws Exception {
        Node node = new Node();
        for (int code : new int[]{500, 503, 307}) {
            memberStatus.set(code);
            node.complete(TOKEN).andExpect(status().isServiceUnavailable()); expectCall("BOOKING_APPROVE", TOKEN);
        }
        memberStatus.set(200); memberBody.set("{\"success\":true}");
        node.complete(TOKEN).andExpect(status().isServiceUnavailable()); expectCall("BOOKING_APPROVE", TOKEN);
        memberBody.set("not-json");
        node.complete(TOKEN).andExpect(status().isServiceUnavailable()); expectCall("BOOKING_APPROVE", TOKEN);
        server.stop(0); server = null;
        node.complete(TOKEN).andExpect(status().isServiceUnavailable());
        assertTrue(calls.isEmpty());
        node.noMutation();
    }
}
