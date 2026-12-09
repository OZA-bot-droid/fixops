package com.fixops.member.notification;

import com.fixops.member.service.NotificationIngressService;
import org.springframework.amqp.core.Message;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

final class NotificationEventDecoder {
    private static final Set<String> FIELDS=Set.of("schemaVersion","eventId","reportId","workOrderId",
        "organizationId","complexId","locationId","reporterMemberId","reporterOccupancyVersion","eventType","occurredAt");
    static NotificationIngressService.Event decode(ObjectMapper json,Message message){
        if(message.getBody().length>16384||!"application/json".equals(message.getMessageProperties().getContentType()))
            throw new IllegalArgumentException("Invalid message envelope");
        try{
            var n=json.readTree(message.getBody());
            if(!n.isObject()||!FIELDS.stream().allMatch(n::has))
                throw new IllegalArgumentException("Invalid event fields");
            if(!n.get("schemaVersion").isIntegralNumber()||!n.get("schemaVersion").canConvertToInt()
                 )throw new IllegalArgumentException("Unsupported schema");
            int version=n.get("schemaVersion").intValue();
            if(version!=1&&version!=2&&version!=3)throw new IllegalArgumentException("Unsupported schema");
            boolean assignment=version==2||(version==3&&n.get("reportId").isNull());
            int expected=FIELDS.size()+(assignment?2:0)+(version==3?1:0);
            if(n.size()!=expected||(assignment&&(!n.has("assignmentHistoryId")||!n.has("assignedTechnicianId")))
                ||(version==3&&!n.has("reporterHomeLocationId")))throw new IllegalArgumentException("Invalid event fields");
            UUID id=UUID.fromString(string(n,"eventId"));
            if(!id.toString().equals(message.getMessageProperties().getMessageId()))throw new IllegalArgumentException("Message identity mismatch");
            String type=string(n,"eventType");
            String route=switch(type){
                case "WORK_ORDER_REPORTED" -> "workorder.reported";
                case "WORK_ORDER_ASSIGNED" -> "workorder.assigned";
                case "WORK_ORDER_COMPLETED" -> "workorder.completed";
                default -> throw new IllegalArgumentException("Unsupported event");
            };
            String exchange=message.getMessageProperties().getReceivedExchange();
            String routing=message.getMessageProperties().getReceivedRoutingKey();
            if(!(NotificationMessagingTopology.EVENTS.equals(exchange)&&route.equals(routing))
                &&!(NotificationMessagingTopology.RETURN.equals(exchange)&&NotificationMessagingTopology.RETURN_KEY.equals(routing)))
                throw new IllegalArgumentException("Unexpected route");
            Long complex=number(n,"complexId",true), occupancy=number(n,"reporterOccupancyVersion",true);
            if(version==3?(occupancy==null||complex==null):occupancy!=null)
                throw new IllegalArgumentException("Invalid household schema");
            Long home=version==3?number(n,"reporterHomeLocationId",false):null;
            Long report=number(n,"reportId",assignment),work=number(n,"workOrderId",!assignment);
            if(assignment&&(report!=null||!"WORK_ORDER_ASSIGNED".equals(type)))throw new IllegalArgumentException("Invalid assignment event");
            return new NotificationIngressService.Event(id,report,work,
                number(n,"organizationId",false),complex,number(n,"locationId",false),
                number(n,"reporterMemberId",false),occupancy,type,Instant.parse(string(n,"occurredAt")),assignment?number(n,"assignmentHistoryId",false):null,assignment?number(n,"assignedTechnicianId",false):null,home);
        }catch(Exception ex){throw new IllegalArgumentException("Invalid notification event",ex);}
    }
    private static String string(JsonNode node,String key){
        var v=node.get(key);
        if(v==null||!v.isString())throw new IllegalArgumentException(key);
        return v.asText();
    }
    private static Long number(JsonNode node,String key,boolean nullable){
        var v=node.get(key);
        if(nullable&&v.isNull())return null;
        if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<=0)throw new IllegalArgumentException(key);
        return v.longValue();
    }
}
