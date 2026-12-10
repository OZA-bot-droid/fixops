package com.fixops.member.notification;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Staged handlers are deliberately not Spring NotificationEventHandler beans.
 * The existing dispatcher therefore remains empty until a reviewed admission change.
 */
@Component
class NotificationV4HandlerCatalog {
    private final NotificationV4HandlerPipeline pipeline;
    private static final Set<NotificationEventV4Decoder.Type> STAGED=Set.of(
        NotificationEventV4Decoder.Type.ASSET_REGISTERED,
        NotificationEventV4Decoder.Type.INVENTORY_REQUESTED,
        NotificationEventV4Decoder.Type.INVENTORY_REQUEST_DECIDED,
        NotificationEventV4Decoder.Type.BOOKING_CONFIRMED,
        NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED);

    NotificationV4HandlerCatalog(NotificationV4HandlerPipeline pipeline){this.pipeline=pipeline;}

    List<NotificationEventHandler> stagedHandlers(){
        return STAGED.stream().map(type->(NotificationEventHandler)new StagedHandler(type,pipeline)).toList();
    }

    // No configuration flag can bypass the admission migration or read authorization.
    List<NotificationEventHandler> admittedHandlers(){return List.of();}

    private record StagedHandler(NotificationEventV4Decoder.Type type,
                                 NotificationV4HandlerPipeline pipeline) implements NotificationEventHandler {
        @Override public void handle(NotificationEventV4Decoder.Event event){
            if(event==null||event.type()!=type)throw new IllegalArgumentException("V4_HANDLER_TYPE_MISMATCH");
            pipeline.handle(event);
        }
    }
}
