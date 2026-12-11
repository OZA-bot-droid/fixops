package com.fixops.workorder.notification;
import java.time.Instant;
import java.util.UUID;
/** Staged personal booking envelope. Household proof must be implemented separately. */
final class BookingNotificationPayload {
    record Event(UUID id,long schedule,long workOrder,long organization,Long complex,long location,long requester,Instant occurredAt) {
        Event {
            if(id==null||occurredAt==null||schedule<=0||workOrder<=0||organization<=0||location<=0||requester<=0||(complex!=null&&complex<=0))
                throw new IllegalArgumentException("INVALID_NOTIFICATION_SCOPE");
        }
        String route(){return "notification.v4.workorder.booking-confirmed";}
        String body(){
            return """
                {"schemaVersion":4,"eventId":"%s","sourceService":"WORKORDER","eventType":"BOOKING_CONFIRMED","occurredAt":"%s","organizationId":"%s","complexId":%s,"locationId":"%s","resourceType":"BOOKING","resourceId":"%s","operationId":null,"actorMemberId":null,"subject":{"workOrderId":"%s","requesterMemberId":"%s","requesterOccupancyVersion":null,"requesterHomeLocationId":null}}
                """.formatted(id,occurredAt,organization,complex==null?"null":"\""+complex+"\"",location,schedule,workOrder,requester);
        }
    }
}
