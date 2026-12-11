package com.fixops.member.notification;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Staged only: the live dispatcher and V34 write gate remain closed. */
@Component
class NotificationV4HandlerPipeline {
    private final NotificationSourceVerificationClient source;
    private final NotificationV4Persistence persistence;
    private final NotificationV4ReceiptService receipts;
    NotificationV4HandlerPipeline(NotificationSourceVerificationClient source,NotificationV4Persistence persistence,
                                  NotificationV4ReceiptService receipts){
        this.source=source;this.persistence=persistence;this.receipts=receipts;
    }

    void handle(NotificationEventV4Decoder.Event event){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        if(!NotificationV4Persistence.supported(event))
            throw new IllegalArgumentException("V4_EVENT_NOT_ADMITTED");
        if(receipts.alreadyProcessed(event))return;
        if(!source.verify(event)){
            // A competing transaction may have committed while the source changed.
            if(receipts.alreadyProcessed(event))return;
            throw new IllegalArgumentException("V4_SOURCE_NOT_VERIFIED");
        }
        // Still claim inside the write transaction: preflight is not a lock.
        persistence.persistVerified(event);
    }
}
