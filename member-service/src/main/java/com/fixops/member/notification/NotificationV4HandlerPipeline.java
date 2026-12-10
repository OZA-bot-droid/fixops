package com.fixops.member.notification;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Staged pipeline, intentionally not registered as a dispatcher handler.
 * Source HTTP verification must never hold the inbox transaction open.
 */
@Component
class NotificationV4HandlerPipeline {
    private final NotificationSourceVerificationClient source;
    private final NotificationV4Persistence persistence;
    NotificationV4HandlerPipeline(NotificationSourceVerificationClient source,NotificationV4Persistence persistence){
        this.source=source;this.persistence=persistence;
    }

    void handle(NotificationEventV4Decoder.Event event){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        if(!NotificationV4Persistence.supported(event))
            throw new IllegalArgumentException("V4_EVENT_NOT_ADMITTED");
        if(!source.verify(event))
            throw new IllegalArgumentException("V4_SOURCE_NOT_VERIFIED");
        persistence.persistVerified(event);
    }
}
