package com.fixops.workorder.grpc.security;

import io.grpc.Context;

public record GrpcAuthContext(String bearer, Long organizationId, Long complexId) {

    public static final Context.Key<GrpcAuthContext> KEY = Context.key("fixops-grpc-auth");


    public static GrpcAuthContext current() {

        return KEY.get();
    }


    @Override
    public String toString() {

        return "GrpcAuthContext[bearer=REDACTED]";
    }
}