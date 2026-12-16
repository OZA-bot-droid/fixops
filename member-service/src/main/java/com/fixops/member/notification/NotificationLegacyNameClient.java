package com.fixops.member.notification;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.NotificationService;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Only enrich an already-authorized inbox page. One bounded WorkOrder call;
 * failures or invalid optional metadata leave the original page untouched. */
@Component
public class NotificationLegacyNameClient {
    private static final Set<String> TYPES=Set.of("WORK_ORDER_REPORTED","WORK_ORDER_ASSIGNED","WORK_ORDER_COMPLETED");
    private final RestClient client;
    private final String key;
    private final AuthSessionCache sessions;
    public NotificationLegacyNameClient(AuthSessionCache sessions,@Value("${WORKORDER_SERVICE_URL:http://127.0.0.1:8083}") String url,
        @Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key){
        this.sessions=sessions;this.key=key;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    record Item(String eventType,Long resourceId){}
    record Check(Long memberId,Long organizationId,Long complexId,List<Item> items){}
    record NamedItem(String eventType,Long resourceId,String resourceName){}
    record Result(Long memberId,Long organizationId,Long complexId,List<NamedItem> names){}
    public NotificationService.Page enrich(JwtAuthenticationToken token,long member,long org,Long complex,NotificationService.Page page){
        if(page==null||page.items().isEmpty()||key==null||key.length()<43||key.startsWith("REPLACE_"))return page;
        var requested=new LinkedHashSet<Item>();
        for(var row:page.items()){
            Item item=item(row);
            if(item!=null)requested.add(item);
        }
        if(requested.isEmpty()||requested.size()>50||token==null)return page;
        var check=new Check(member,org,complex,List.copyOf(requested));
        try{
            var result=client.post().uri("/internal/notifications/workorders/read-names-batch")
                .header("Authorization","Bearer "+token.getToken().getTokenValue()).header("X-FixOps-Notification-Key",key)
                .body(check).retrieve().body(Result.class);
            var labels=validated(check,result);
            if(labels.isEmpty()||!stillActive(token,member))return page;
            var rows=new ArrayList<Map<String,Object>>();
            for(var row:page.items()){
                Item item=item(row);String name=item==null?null:labels.get(item);
                if(name==null){rows.add(row);continue;}
                var copy=new LinkedHashMap<String,Object>(row);copy.put("resource_name",name);rows.add(copy);
            }
            return new NotificationService.Page(List.copyOf(rows),page.nextCursor());
        }catch(RestClientException|IllegalArgumentException ex){return page;}
    }
    static Map<Item,String> validated(Check check,Result result){
        if(result==null||!Objects.equals(check.memberId(),result.memberId())||!Objects.equals(check.organizationId(),result.organizationId())
            ||!Objects.equals(check.complexId(),result.complexId())||result.names()==null||result.names().size()>check.items().size())return Map.of();
        var allowed=new HashSet<>(check.items());var seen=new HashSet<Item>();var names=new LinkedHashMap<Item,String>();
        for(var value:result.names()){
            if(value==null)return Map.of();
            var item=new Item(value.eventType(),value.resourceId());
            if(!allowed.contains(item)||!seen.add(item))return Map.of();
            String name=NotificationVerifiedItems.clean(value.resourceName());if(name!=null)names.put(item,name);
        }
        return Map.copyOf(names);
    }
    private static Item item(Map<String,Object> row){
        if(!(row.get("event_type") instanceof String type)||!TYPES.contains(type)||!(row.get("resource_id") instanceof String id))return null;
        try{long value=Long.parseLong(id);return value>0?new Item(type,value):null;}catch(NumberFormatException ex){return null;}
    }
    private boolean stillActive(JwtAuthenticationToken auth,long member){
        try{
            var token=auth.getToken();
            if(!Long.toString(member).equals(token.getSubject())||token.getExpiresAt()==null||!token.getExpiresAt().isAfter(Instant.now()))return false;
            var sid=UUID.fromString(token.getClaimAsString("sid"));
            Object type=token.getClaims().getOrDefault("account_type","PERSONAL");
            if("HOUSEHOLD".equals(type)){
                Object version=token.getClaims().get("occupancy_version");
                return (version instanceof Integer||version instanceof Long)&&sessions.isHouseholdActive(sid,member,((Number)version).longValue());
            }
            return "PERSONAL".equals(type)&&!token.hasClaim("occupancy_version")&&sessions.isActive(sid,member);
        }catch(RuntimeException ex){return false;}
    }
}
