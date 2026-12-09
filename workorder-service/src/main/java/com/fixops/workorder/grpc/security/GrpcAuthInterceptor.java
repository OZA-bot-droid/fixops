package com.fixops.workorder.grpc.security;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class GrpcAuthInterceptor implements ServerInterceptor {

    private final byte[] serviceKey;


    public GrpcAuthInterceptor(String key) {

        if (key == null || key.startsWith("REPLACE_") || !key.matches("[!-~]{43,}")) {

            throw new IllegalArgumentException("Invalid WorkOrder gRPC service key");
        }
        serviceKey = key.getBytes(StandardCharsets.UTF_8);
    }


    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call, Metadata headers,
                                                                 ServerCallHandler<ReqT, RespT> next) {

        try {

            // 호출 서비스 확인
            String service = single(headers, "x-fixops-service");

            // 서비스 간 인증 키
            String key = single(headers, "x-fixops-service-key");

            // 사용자 인증 토큰
            String bearer = single(headers, "authorization");


            // 인증 정보 검증
            if (!"mcp".equals(service) || key == null || !MessageDigest.isEqual(serviceKey, key.getBytes(
                    StandardCharsets.UTF_8)) || bearer == null || !bearer.matches("Bearer [A-Za-z0-9._~+/=-]+")) {

                return reject(call, Status.UNAUTHENTICATED);
            }


            // 조직 ID 검증
            Long organizationId = positive(single(headers, "x-organization-id"));


            // 단지 ID 검증
            String complexValue = single(headers, "x-complex-id");

            Long complexId = complexValue == null ? null : positive(complexValue);


            // 인증 정보를 gRPC Context에 저장
            GrpcAuthContext authContext = new GrpcAuthContext(bearer, organizationId, complexId);


            Context context = Context.current().withValue(GrpcAuthContext.KEY, authContext);


            // 다음 RPC 처리 단계로 전달
            return Contexts.interceptCall(context, call, headers, next);

        } catch (IllegalArgumentException ex) {

            return reject(call, Status.INVALID_ARGUMENT);
        }
    }


    // Metadata 단일 값 조회
    private static String single(Metadata headers, String name) {

        Metadata.Key<String> key = Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER);

        Iterable<String> values = headers.getAll(key);

        if (values == null) {
            return null;
        }

        var iterator = values.iterator();

        String value = iterator.next();

        // 중복 Metadata 방지
        if (iterator.hasNext()) {

            throw new IllegalArgumentException("Duplicate metadata");
        }

        return value;
    }


    // 양수 ID 검증
    private static Long positive(String value) {

        if (value == null || !value.matches("[0-9]{1,19}")) {
            throw new IllegalArgumentException("Invalid scope");
        }
        long id = Long.parseLong(value);

        if (id <= 0) {

            throw new IllegalArgumentException("Invalid scope");
        }

        return id;
    }


    // 잘못된 요청 차단
    private static <ReqT, RespT> ServerCall.Listener<ReqT> reject(ServerCall<ReqT, RespT> call, Status status) {

        call.close(status, new Metadata());

        return new ServerCall.Listener<>() {
        };
    }
}