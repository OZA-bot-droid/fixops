package com.fixops.member.notification;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
final class NotificationEventDispatcher {
    enum Result { ACCEPTED, UNSUPPORTED }
    private final Map<NotificationEventV4Decoder.Type,NotificationEventHandler> handlers;

    NotificationEventDispatcher(List<NotificationEventHandler> candidates){
        var registry=new EnumMap<NotificationEventV4Decoder.Type,NotificationEventHandler>(NotificationEventV4Decoder.Type.class);
        for(var handler:candidates){
            Objects.requireNonNull(handler,"Null notification handler");
            var type=Objects.requireNonNull(handler.type(),"Null notification event type");
            if(registry.putIfAbsent(type,handler)!=null)
                throw new IllegalStateException("Duplicate notification handler: "+type);
        }
        handlers=Map.copyOf(registry);
    }

    Result dispatch(NotificationEventV4Decoder.Event event){
        Objects.requireNonNull(event,"Missing notification event");
        var handler=handlers.get(event.type());
        if(handler==null)return Result.UNSUPPORTED;
        // Phase 5-D-3 deliberately has no concrete handlers. Before registering
        // one, its transaction, receipt, write gate and live visibility must be ready.
        handler.handle(event);
        return Result.ACCEPTED;
    }
}
