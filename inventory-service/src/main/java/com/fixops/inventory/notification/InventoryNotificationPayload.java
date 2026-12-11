package com.fixops.inventory.notification;

import java.time.Instant;
import java.util.UUID;

/** Immutable V4 envelope; typed fields only, no user-provided text. */
final class InventoryNotificationPayload {
    record Event(UUID id,long request,long organization,long requester,long actor,String type,String decision,Instant occurredAt) {
        Event {
            if(id==null||occurredAt==null||request<=0||organization<=0||requester<=0||actor<=0)
                throw new IllegalArgumentException("INVALID_NOTIFICATION_SCOPE");
            if(!("INVENTORY_REQUESTED".equals(type)&&decision==null
                ||"INVENTORY_REQUEST_DECIDED".equals(type)&&("APPROVED".equals(decision)||"REJECTED".equals(decision))))
                throw new IllegalArgumentException("INVALID_NOTIFICATION_TYPE");
        }
        String route(){return "INVENTORY_REQUESTED".equals(type)?"notification.v4.inventory.requested":"notification.v4.inventory.request-decided";}
        String body(){
            String subject="{\"requesterMemberId\":\""+requester+"\""+(decision==null?"":",\"decision\":\""+decision+"\"")+"}";
            return """
                {"schemaVersion":4,"eventId":"%s","sourceService":"INVENTORY","eventType":"%s","occurredAt":"%s","organizationId":"%s","complexId":null,"locationId":null,"resourceType":"PART_REQUEST","resourceId":"%s","operationId":null,"actorMemberId":"%s","subject":%s}
                """.formatted(id,type,occurredAt,organization,request,actor,subject);
        }
    }
}
