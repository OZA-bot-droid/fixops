package com.fixops.member.notification;

/**
 * One handler per V4 type. Implementations must authorize the event and recipients,
 * persist receipts and inbox rows atomically, and return only after commit.
 * No handler is registered in Phase 5-D-3.
 */
interface NotificationEventHandler {
    NotificationEventV4Decoder.Type type();
    void handle(NotificationEventV4Decoder.Event event);
}
