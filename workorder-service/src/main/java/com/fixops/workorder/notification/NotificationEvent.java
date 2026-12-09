package com.fixops.workorder.notification;

import java.time.Instant;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;

record NotificationEvent(UUID eventId, Long reportId, Long workOrderId, Long organizationId, Long complexId,
                         Long locationId, Long reporterMemberId, Long reporterOccupancyVersion,
                         String eventType, Instant occurredAt, Long assignmentHistoryId, Long assignedTechnicianId, Long reporterHomeLocationId) {
    NotificationEvent(UUID eventId,Long reportId,Long workOrderId,Long organizationId,Long complexId,Long locationId,Long reporterMemberId,Long reporterOccupancyVersion,String eventType,Instant occurredAt,Long assignmentHistoryId,Long assignedTechnicianId){
        this(eventId,reportId,workOrderId,organizationId,complexId,locationId,reporterMemberId,reporterOccupancyVersion,eventType,occurredAt,assignmentHistoryId,assignedTechnicianId,null);
    }
    NotificationEvent(UUID eventId,Long reportId,Long workOrderId,Long organizationId,Long complexId,Long locationId,Long reporterMemberId,Long reporterOccupancyVersion,String eventType,Instant occurredAt){
        this(eventId,reportId,workOrderId,organizationId,complexId,locationId,reporterMemberId,reporterOccupancyVersion,eventType,occurredAt,null,null);
    }
    String route(){
        return switch(eventType){
            case "WORK_ORDER_REPORTED" -> "workorder.reported";
            case "WORK_ORDER_ASSIGNED" -> "workorder.assigned";
            case "WORK_ORDER_COMPLETED" -> "workorder.completed";
            default -> throw new IllegalArgumentException("Unsupported event type");
        };
    }
    Map<String,Object> payload(){
        boolean assignment=assignmentHistoryId!=null;
        boolean household=reporterOccupancyVersion!=null;
        if(household ? !positive(reporterHomeLocationId) : reporterHomeLocationId!=null)
            throw new IllegalArgumentException("Invalid reporter home scope");
        if(assignment ? (!positive(assignmentHistoryId)||!positive(assignedTechnicianId)||reportId!=null||!positive(workOrderId)||!"WORK_ORDER_ASSIGNED".equals(eventType)) : (assignedTechnicianId!=null||!positive(reportId)))
            throw new IllegalArgumentException("Invalid assignment scope");
        if(eventId==null||occurredAt==null||!positive(organizationId)
            ||!positive(locationId)||!positive(reporterMemberId)||!optional(workOrderId)||!optional(complexId)
            ||!optional(reporterOccupancyVersion)||(reporterOccupancyVersion!=null&&complexId==null))
            throw new IllegalArgumentException("Invalid event scope");
        route();
        Map<String,Object> data=new LinkedHashMap<>();
        data.put("schemaVersion",household?3:(assignment?2:1));
        if(household)data.put("reporterHomeLocationId",reporterHomeLocationId);
        if(assignment){data.put("assignmentHistoryId",assignmentHistoryId);data.put("assignedTechnicianId",assignedTechnicianId);}
        data.put("eventId",eventId.toString());
        data.put("reportId",reportId);
        data.put("workOrderId",workOrderId);
        data.put("organizationId",organizationId);
        data.put("complexId",complexId);
        data.put("locationId",locationId);
        data.put("reporterMemberId",reporterMemberId);
        data.put("reporterOccupancyVersion",reporterOccupancyVersion);
        data.put("eventType",eventType);
        data.put("occurredAt",occurredAt.toString());
        return data;
    }
    private static boolean positive(Long v){return v!=null&&v>0;}
    private static boolean optional(Long v){return v==null||positive(v);}
}
