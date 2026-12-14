package com.fixops.member.notification;

import org.springframework.amqp.core.Message;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

final class NotificationEventV4Decoder {
    private static final Set<String> FIELDS=Set.of("schemaVersion","eventId","sourceService","eventType","occurredAt",
        "organizationId","complexId","locationId","resourceType","resourceId","operationId","actorMemberId","subject");
    enum Type {
        ORGANIZATION_REQUESTED("MEMBER","ORGANIZATION","notification.v4.member.organization-requested"),
        ORGANIZATION_APPROVED("MEMBER","ORGANIZATION","notification.v4.member.organization-approved"),
        ORGANIZATION_REJECTED("MEMBER","ORGANIZATION","notification.v4.member.organization-rejected"),
        MEMBER_JOIN_DECIDED("MEMBER","JOIN_REQUEST","notification.v4.member.join-decided"),
        ASSET_REGISTERED("ASSET","ASSET","notification.v4.asset.registered"),
        INVENTORY_REQUESTED("INVENTORY","PART_REQUEST","notification.v4.inventory.requested"),
        INVENTORY_REQUEST_DECIDED("INVENTORY","PART_REQUEST","notification.v4.inventory.request-decided"),
        BOOKING_CONFIRMED("WORKORDER","BOOKING","notification.v4.workorder.booking-confirmed"),
        AI_DOCUMENT_INDEXED("AI","RAG_DOCUMENT","notification.v4.ai.document-indexed");
        final String source,resource,route;
        Type(String source,String resource,String route){this.source=source;this.resource=resource;this.route=route;}
    }
    sealed interface Subject permits Empty,Join,Requester,Decision,Booking {}
    record Empty() implements Subject {}
    record Join(long applicantMemberId,String decision) implements Subject {}
    record Requester(long requesterMemberId) implements Subject {}
    record Decision(long requesterMemberId,String decision) implements Subject {}
    record Booking(long workOrderId,long requesterMemberId,Long occupancyVersion,Long homeLocationId) implements Subject {}
    record Event(UUID eventId,Type type,Instant occurredAt,long organizationId,Long complexId,Long locationId,
                 long resourceId,UUID operationId,Long actorMemberId,Subject subject) {}

    // Only called after the consumer's size/content-type check. No runtime admission here.
    static boolean isV4(JsonNode n){
        return n!=null&&n.isObject()&&n.has("schemaVersion")&&n.get("schemaVersion").isIntegralNumber()
            &&n.get("schemaVersion").canConvertToInt()&&n.get("schemaVersion").intValue()==4;
    }
    static Event decode(JsonNode n,Message msg){
        exact(n,FIELDS);
        if(!isV4(n))throw new IllegalArgumentException("Unsupported schema");
        UUID eventId=uuid(n,"eventId",false);
        if(!eventId.toString().equals(msg.getMessageProperties().getMessageId()))throw new IllegalArgumentException("Message identity mismatch");
        Type type=Type.valueOf(str(n,"eventType"));
        if(!type.source.equals(str(n,"sourceService"))||!type.resource.equals(str(n,"resourceType")))
            throw new IllegalArgumentException("Invalid event registry");
        var p=msg.getMessageProperties();
        // Retry return is a separate trusted broker path; attempt header is checked by consumer.
        if(!(NotificationMessagingTopology.EVENTS.equals(p.getReceivedExchange())&&type.route.equals(p.getReceivedRoutingKey()))
            &&!(NotificationMessagingTopology.RETURN.equals(p.getReceivedExchange())&&NotificationMessagingTopology.RETURN_KEY.equals(p.getReceivedRoutingKey())))
            throw new IllegalArgumentException("Unexpected route");
        String time=str(n,"occurredAt");
        if(!time.endsWith("Z"))throw new IllegalArgumentException("UTC timestamp required");
        Instant instant=Instant.parse(time);
        Long complex=id(n,"complexId",true);
        var q=n.get("subject");
        Subject subject=switch(type){
            case ASSET_REGISTERED,ORGANIZATION_REQUESTED,ORGANIZATION_APPROVED,ORGANIZATION_REJECTED -> {exact(q,Set.of());yield new Empty();}
            case MEMBER_JOIN_DECIDED -> {exact(q,Set.of("applicantMemberId","decision"));yield new Join(id(q,"applicantMemberId",false),decision(q));}
            case INVENTORY_REQUESTED,AI_DOCUMENT_INDEXED -> {exact(q,Set.of("requesterMemberId"));yield new Requester(id(q,"requesterMemberId",false));}
            case INVENTORY_REQUEST_DECIDED -> {exact(q,Set.of("requesterMemberId","decision"));yield new Decision(id(q,"requesterMemberId",false),decision(q));}
            case BOOKING_CONFIRMED -> {
                exact(q,Set.of("workOrderId","requesterMemberId","requesterOccupancyVersion","requesterHomeLocationId"));
                Long occupancy=id(q,"requesterOccupancyVersion",true),home=id(q,"requesterHomeLocationId",true);
                if((occupancy==null)!=(home==null)||(occupancy!=null&&complex==null))throw new IllegalArgumentException("Invalid household snapshot");
                yield new Booking(id(q,"workOrderId",false),id(q,"requesterMemberId",false),occupancy,home);
            }
        };
        long organization=id(n,"organizationId",false), resource=id(n,"resourceId",false);
        Long location=id(n,"locationId",true),actor=id(n,"actorMemberId",true);
        UUID operation=uuid(n,"operationId",true);
        if(OrganizationNotificationInbox.lifecycle(type)&&(organization!=resource||complex!=null||location!=null||operation!=null||actor==null))
            throw new IllegalArgumentException("Invalid organization notification scope");
        return new Event(eventId,type,instant,organization,complex,location,resource,operation,actor,subject);
    }
    private static void exact(JsonNode n,Set<String> fields){
        if(n==null||!n.isObject()||n.size()!=fields.size()||!fields.stream().allMatch(n::has))
            throw new IllegalArgumentException("Invalid fields");
    }
    private static String str(JsonNode n,String k){
        var v=n.get(k);if(v==null||!v.isString())throw new IllegalArgumentException(k);return v.asText();
    }
    private static Long id(JsonNode n,String k,boolean nullable){
        if(nullable&&n.get(k).isNull())return null;
        String s=str(n,k);if(!s.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException(k);
        return Long.parseLong(s);
    }
    private static UUID uuid(JsonNode n,String k,boolean nullable){
        if(nullable&&n.get(k).isNull())return null;
        String s=str(n,k);UUID u=UUID.fromString(s);
        if(!u.toString().equals(s))throw new IllegalArgumentException(k);return u;
    }
    private static String decision(JsonNode n){
        String s=str(n,"decision");if(!Set.of("APPROVED","REJECTED").contains(s))throw new IllegalArgumentException("decision");return s;
    }
}
