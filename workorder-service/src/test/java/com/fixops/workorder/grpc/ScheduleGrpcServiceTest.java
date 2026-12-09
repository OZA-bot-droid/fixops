package com.fixops.workorder.grpc;

import com.fixops.workorder.booking.service.AvailabilityService;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.grpc.security.GrpcAuthInterceptor;
import com.fixops.workorder.grpc.service.ScheduleGrpcService;

import com.fixops.workorder.grpc.v1.AvailabilityRequest;
import com.fixops.workorder.grpc.v1.ScheduleQueryServiceGrpc;

import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class ScheduleGrpcServiceTest {

    private static final String KEY = "test-only-key-0123456789012345678901234567890123";

    private Server server;

    private ManagedChannel channel;

    private AvailabilityService availabilityService;


    @BeforeEach
    void start() throws Exception {

        availabilityService = mock(AvailabilityService.class);

        String name = InProcessServerBuilder.generateName();


        server = InProcessServerBuilder.forName(name).directExecutor().addService(
                ServerInterceptors.intercept(new ScheduleGrpcService(availabilityService),
                                             new GrpcAuthInterceptor(KEY))).build().start();


        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
    }


    @AfterEach
    void stop() {

        channel.shutdownNow();

        server.shutdownNow();
    }


    private ScheduleQueryServiceGrpc.ScheduleQueryServiceBlockingStub stub(String key) {

        Metadata headers = new Metadata();

        put(headers, "authorization", "Bearer test-token");
        put(headers, "x-fixops-service", "mcp");
        put(headers, "x-fixops-service-key", key);
        put(headers, "x-organization-id", "12");
        put(headers, "x-complex-id", "34");


        return ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers));
    }


    private static void put(Metadata headers, String name, String value) {

        headers.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value);
    }


    private AvailabilityRequest request(String date) {

        return AvailabilityRequest.newBuilder().setWorkOrderId(1).setDate(date).build();
    }


    // 잘못된 서비스 인증 키
    @Test
    void rejectsInvalidServiceKey() {

        var ex = assertThrows(StatusRuntimeException.class,
                              () -> stub("wrong").getAvailableSlots(request("2026-12-07")));

        assertEquals(Status.Code.UNAUTHENTICATED, ex.getStatus().getCode());

        verifyNoInteractions(availabilityService);
    }


    // 존재하지 않는 날짜
    @Test
    void rejectsInvalidDate() {

        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getAvailableSlots(request("2026-02-30")));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());

        verifyNoInteractions(availabilityService);
    }


    // 조직 및 단지 권한 검증 결과 전달
    @Test
    void passesAuthenticatedScopeAndMapsDenied() {

        when(availabilityService.getAvailableSlotsForScope(1L, LocalDate.of(2026, 12, 7), "Bearer test-token", 12L,
                                                           34L)).thenThrow(
                new BusinessException(ErrorCode.ORG_ACCESS_DENIED));


        var ex = assertThrows(StatusRuntimeException.class, () -> stub(KEY).getAvailableSlots(request("2026-12-07")));


        assertEquals(Status.Code.PERMISSION_DENIED, ex.getStatus().getCode());


        verify(availabilityService).getAvailableSlotsForScope(1L, LocalDate.of(2026, 12, 7), "Bearer test-token", 12L,
                                                              34L);
    }

    @Test
    void rejectsMalformedScopeAndDuplicateMetadata() {
        for (String org : new String[]{null, "", "+12", "-1", "9223372036854775808"}) {
            Metadata headers = new Metadata();
            put(headers, "authorization", "Bearer test-token");
            put(headers, "x-fixops-service", "mcp");
            put(headers, "x-fixops-service-key", KEY);
            if (org != null) put(headers, "x-organization-id", org);
            var stub = ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
                MetadataUtils.newAttachHeadersInterceptor(headers));
            assertEquals(Status.Code.INVALID_ARGUMENT, assertThrows(StatusRuntimeException.class,
                () -> stub.getAvailableSlots(request("2026-12-07"))).getStatus().getCode());
        }
        Metadata headers = new Metadata();
        put(headers, "authorization", "Bearer test-token");
        put(headers, "x-fixops-service", "mcp");
        put(headers, "x-fixops-service-key", KEY);
        put(headers, "x-organization-id", "12");
        put(headers, "x-organization-id", "13");
        var stub = ScheduleQueryServiceGrpc.newBlockingStub(channel).withInterceptors(
            MetadataUtils.newAttachHeadersInterceptor(headers));
        assertEquals(Status.Code.INVALID_ARGUMENT, assertThrows(StatusRuntimeException.class,
            () -> stub.getAvailableSlots(request("2026-12-07"))).getStatus().getCode());
        verifyNoInteractions(availabilityService);
    }

    @Test
    void rejectsInvalidConfiguredKeys() {
        for (String key : new String[]{null, "", "REPLACE_" + "x".repeat(48), "x".repeat(43)+" "}) {
            assertThrows(IllegalArgumentException.class, () -> new GrpcAuthInterceptor(key));
        }
    }
}
