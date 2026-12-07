package com.fixops.workorder.grpc.config;

import com.fixops.workorder.grpc.security.GrpcAuthInterceptor;
import com.fixops.workorder.grpc.service.ScheduleGrpcService;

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

            ScheduleGrpcService scheduleGrpcService,

            @Value("${fixops.grpc.host}") String host,

            @Value("${fixops.grpc.port}") int port,

            @Value("${fixops.grpc.service-key}") String serviceKey

    ) throws IOException {


        Server server = NettyServerBuilder.forAddress(new InetSocketAddress(host, port))

                // gRPC Service 및 Interceptor 등록
                .addService(ServerInterceptors.intercept(scheduleGrpcService, new GrpcAuthInterceptor(serviceKey)))

                // 최대 요청 메시지 크기: 64KB
                .maxInboundMessageSize(64 * 1024)

                .build().start();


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