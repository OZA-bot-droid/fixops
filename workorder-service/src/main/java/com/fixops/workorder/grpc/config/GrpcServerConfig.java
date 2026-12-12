package com.fixops.workorder.grpc.config;

import com.fixops.workorder.grpc.security.GrpcAuthInterceptor;
import com.fixops.workorder.grpc.service.ScheduleGrpcService;
import com.fixops.workorder.grpc.service.ScheduleCommandGrpcService;

import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;

@Configuration
@ConditionalOnProperty(prefix = "fixops.grpc", name = "enabled", havingValue = "true")
public class GrpcServerConfig {

    @Bean(destroyMethod = "close")
    public GrpcServerHandle grpcServer(

            // 기존 예약 조회 서비스
            ScheduleGrpcService scheduleGrpcService,

            // 신규 예약 변경 서비스
            ScheduleCommandGrpcService scheduleCommandGrpcService,

            @Value("${fixops.grpc.host}") String host,

            @Value("${fixops.grpc.port}") int port,

            @Value("${fixops.grpc.service-key}") String serviceKey,

            @Value("${fixops.grpc.command-enabled:false}") boolean commandEnabled

    ) throws IOException {

        // 1. 공통 gRPC 인증 Interceptor
        GrpcAuthInterceptor authInterceptor = new GrpcAuthInterceptor(serviceKey);

        // 2. gRPC 서버 Builder 생성
        NettyServerBuilder builder = NettyServerBuilder.forAddress(new InetSocketAddress(host, port));

        // 3. 방문 예약 조회 Service 등록
        builder.addService(ServerInterceptors.intercept(scheduleGrpcService, authInterceptor));

        // 4. 방문 예약 변경 기능이 활성화된 경우에만 등록
        if (commandEnabled) {

            builder.addService(ServerInterceptors.intercept(scheduleCommandGrpcService, authInterceptor));
        }

        // 5. 최대 요청 메시지 크기 제한
        builder.maxInboundMessageSize(64 * 1024);

        // 6. gRPC Server 실행
        Server server = builder.build().start();

        return new GrpcServerHandle(server);
    }

    // Spring Boot 종료 시 gRPC Server 함께 종료
    public record GrpcServerHandle(Server server) implements AutoCloseable {

        @Override
        public void close() {

            server.shutdown();

            try {

                if (!server.awaitTermination(5, TimeUnit.SECONDS)) {

                    server.shutdownNow();
                }
            } catch (InterruptedException ex) {

                server.shutdownNow();

                Thread.currentThread().interrupt();
            }
        }
    }
}