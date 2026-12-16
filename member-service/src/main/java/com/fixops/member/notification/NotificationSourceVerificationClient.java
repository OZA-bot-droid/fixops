package com.fixops.member.notification;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.MediaType;

@Component
class NotificationSourceVerificationClient {
    private final Map<String,Endpoint> endpoints;
    private final NotificationJoinSourceVerification joins;
    private record Endpoint(RestClient client,String key,String path){}
    NotificationSourceVerificationClient(NotificationJoinSourceVerification joins,
        @Value("${ASSET_SERVICE_URL:http://127.0.0.1:8082}") String assetUrl,
        @Value("${ASSET_NOTIFICATION_INTERNAL_KEY:}") String assetKey,
        @Value("${INVENTORY_SERVICE_URL:http://127.0.0.1:8084}") String inventoryUrl,
        @Value("${INVENTORY_NOTIFICATION_INTERNAL_KEY:}") String inventoryKey,
        @Value("${WORKORDER_SERVICE_URL:http://127.0.0.1:8083}") String workorderUrl,
        @Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String workorderKey,
        @Value("${AI_SERVICE_URL:http://127.0.0.1:8085}") String aiUrl,
        @Value("${AI_NOTIFICATION_INTERNAL_KEY:}") String aiKey){
        this.joins=joins;
        endpoints=Map.of("ASSET",endpoint(assetUrl,assetKey,"assets"),
            "INVENTORY",endpoint(inventoryUrl,inventoryKey,"inventory"),
            "WORKORDER",endpoint(workorderUrl,workorderKey,"bookings"),
            "AI",endpoint(aiUrl,aiKey,"documents"));
    }
    private static Endpoint endpoint(String url,String key,String path){
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        return new Endpoint(RestClient.builder().baseUrl(url).requestFactory(factory).build(),key,
            "/internal/notifications/"+path+"/check");
    }
    boolean verify(NotificationEventV4Decoder.Event e) {
        if (e.type() ==
                NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED) {
            return joins.verify(e);
        }
        Map<String, Object> request = proofRequest(e);
        if (request == null) {
            return false;
        }
        Endpoint ep = endpoints.get(e.type().source);
        if (ep == null || ep.key().length() < 43) {
            throw unavailable();
        }
        String path = (
            "INVENTORY".equals(e.type().source)
            || "WORKORDER".equals(e.type().source)
            || "AI".equals(e.type().source)
        )
            ? ep.path().replace("/check", "/event-check")
            : ep.path();
        try {
            var response = ep.client()
                .post()
                .uri(path)
                .headers(h -> h.setBearerAuth(ep.key()))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .onStatus(
                    status -> !status.is2xxSuccessful()
                        && !status.isError(),
                    (req, res) -> {
                        throw unavailable();
                    }
                )
                .body(tools.jackson.databind.JsonNode.class);
            return matches(request, response);
        } catch (RestClientResponseException ex) {
            org.slf4j.LoggerFactory.getLogger(getClass())
                .warn(
                    "Notification source verification failed: eventId={}, source={}, status={}",
                    e.eventId(),
                    e.type().source,
                    ex.getStatusCode().value()
                );
            int status = ex.getStatusCode().value();
            if (status == 404
                    || status == 400
                    || status == 422) {
                return false;
            }
            throw unavailable();
        } catch (RestClientException ex) {
            org.slf4j.LoggerFactory.getLogger(getClass())
                .warn(
                    "Notification source unavailable: eventId={}, source={}, type={}",
                    e.eventId(),
                    e.type().source,
                    ex.getClass().getSimpleName()
                );
            throw unavailable();
        }
    }
    static Map<String,Object> proofRequest(NotificationEventV4Decoder.Event e){
        var r=request(e);
        if(r==null)return null;
        if(e.type()==NotificationEventV4Decoder.Type.BOOKING_CONFIRMED){
            if(e.actorMemberId()!=null||e.operationId()!=null)return null;
            r.put("eventId",e.eventId().toString());
            r.put("occurredAt",e.occurredAt().toString());
            return r;
        }
        if(e.type()==NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED){
            if(e.actorMemberId()!=null||!e.eventId().equals(e.operationId()))return null;
            r.put("eventId",e.eventId().toString());r.put("occurredAt",e.occurredAt().toString());return r;
        }
        if(!"INVENTORY".equals(e.type().source))return r;
        if(e.actorMemberId()==null||e.actorMemberId()<=0||e.operationId()!=null)return null;
        r.put("eventId",e.eventId().toString());
        r.put("actorMemberId",e.actorMemberId());
        r.put("occurredAt",e.occurredAt().toString());
        return r;
    }
    static Map<String,Object> request(NotificationEventV4Decoder.Event e){
        Map<String,Object> r=new LinkedHashMap<>();
        r.put("resourceId",e.resourceId());r.put("organizationId",e.organizationId());
        r.put("complexId",e.complexId());r.put("locationId",e.locationId());
        switch(e.type()){
            case ASSET_REGISTERED -> {if(e.locationId()==null||!(e.subject() instanceof NotificationEventV4Decoder.Empty))return null;}
            case INVENTORY_REQUESTED -> {
                if(e.complexId()!=null||e.locationId()!=null||!(e.subject() instanceof NotificationEventV4Decoder.Requester s))return null;
                r.put("requesterMemberId",s.requesterMemberId());r.put("status","REQUESTED");
            }
            case INVENTORY_REQUEST_DECIDED -> {
                if(e.complexId()!=null||e.locationId()!=null||!(e.subject() instanceof NotificationEventV4Decoder.Decision s))return null;
                r.put("requesterMemberId",s.requesterMemberId());r.put("status",s.decision());
            }
            case BOOKING_CONFIRMED -> {
                if(e.locationId()==null||!(e.subject() instanceof NotificationEventV4Decoder.Booking s)
                    ||(s.occupancyVersion()==null)!=(s.homeLocationId()==null)
                    ||(s.occupancyVersion()!=null&&(e.complexId()==null||!e.locationId().equals(s.homeLocationId()))))return null;
                r.put("workOrderId",s.workOrderId());r.put("requesterMemberId",s.requesterMemberId());
                r.put("requesterOccupancyVersion",s.occupancyVersion());r.put("requesterHomeLocationId",s.homeLocationId());
            }
            case AI_DOCUMENT_INDEXED -> {
                if(e.locationId()!=null||e.operationId()==null||!(e.subject() instanceof NotificationEventV4Decoder.Requester s))return null;
                r.put("requesterMemberId",s.requesterMemberId());r.put("operationId",e.operationId().toString());
            }
            default -> {return null;}
        }
        return r;
    }
    static boolean matches(Map<String,Object> request,tools.jackson.databind.JsonNode response){
        if(response==null||!response.isObject()||response.size()!=request.size())return false;
        for(var entry:request.entrySet()){
            var n=response.get(entry.getKey());var value=entry.getValue();
            if(n==null)return false;
            if(value==null){if(!n.isNull())return false;}
            else if(value instanceof Number number){
                if(!n.isIntegralNumber()||!n.canConvertToLong()||n.longValue()!=number.longValue())return false;
            }else if(!n.isString()||!Objects.equals(value,n.asText()))return false;
        }
        return true;
    }
    private static TransientDataAccessResourceException unavailable(){
        return new TransientDataAccessResourceException("Notification source verification unavailable");
    }
}
