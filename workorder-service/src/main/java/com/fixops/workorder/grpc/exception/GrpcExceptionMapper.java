package com.fixops.workorder.grpc.exception;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

public final class GrpcExceptionMapper {

    private GrpcExceptionMapper() {
    }


    public static StatusRuntimeException toStatus(BusinessException ex) {

        ErrorCode code = ex.getErrorCode();

        Status status = switch (code) {

            case INVALID_INPUT -> Status.INVALID_ARGUMENT;

            case UNAUTHENTICATED, SESSION_NOT_ACTIVE -> Status.UNAUTHENTICATED;

            case ORG_ACCESS_DENIED -> Status.PERMISSION_DENIED;

            case RESOURCE_NOT_FOUND -> Status.NOT_FOUND;

            case BOOKING_CONFLICT, INVALID_STATE_TRANSITION, IDEMPOTENCY_KEY_REUSE -> Status.FAILED_PRECONDITION;

            case RESOURCE_LOCK_CONFLICT, RESOURCE_VERSION_CONFLICT -> Status.ABORTED;

            case RATE_LIMITED -> Status.RESOURCE_EXHAUSTED;

            case SESSION_STORE_UNAVAILABLE, DEPENDENCY_UNAVAILABLE, AI_PROVIDER_UNAVAILABLE -> Status.UNAVAILABLE;
        };


        // 기존 FixOps 에러 코드 전달
        Metadata trailers = new Metadata();

        trailers.put(Metadata.Key.of("fixops-error-code", Metadata.ASCII_STRING_MARSHALLER), code.getCode());


        return status.withDescription(code.getCode()).asRuntimeException(trailers);
    }
}