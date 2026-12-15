package com.fixops.member.notification;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.MediaType;

@Component
class NotificationV4AiBatchClient {
    record Item(Long resourceId,UUID operationId) {}
    record Check(Long memberId,Long organizationId,Long complexId,List<Item> items) {}
    record Result(Long memberId,Long organizationId,Long complexId,List<Item> verified,Map<String,String> resourceNames) {
        Result(Long memberId,Long organizationId,Long complexId,List<Item> verified){this(memberId,organizationId,complexId,verified,Map.of());}
    }
    private final RestClient client;
    private final String key;
    NotificationV4AiBatchClient(@Value("${AI_SERVICE_URL:http://127.0.0.1:8085}") String url,
        @Value("${AI_NOTIFICATION_INTERNAL_KEY:}") String key) {
        this.key=key;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(4));client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    Set<Item> verify(long member,long org,Long complex,List<Item> items) {
        if(items.isEmpty())return Set.of();
        if(items.size()>100||new HashSet<>(items).size()!=items.size()||key==null||key.length()<43||key.startsWith("REPLACE_"))throw unavailable();
        try {
            var result=client.post().uri("/internal/notifications/documents/read-check-batch").headers(h->h.setBearerAuth(key))
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(new Check(member,org,complex,items)).retrieve().body(Result.class);
            if(result==null||!Objects.equals(result.memberId(),member)||!Objects.equals(result.organizationId(),org)||!Objects.equals(result.complexId(),complex)
                ||result.verified()==null||result.verified().stream().anyMatch(Objects::isNull)||new HashSet<>(result.verified()).size()!=result.verified().size()||!items.containsAll(result.verified()))throw unavailable();
            return NotificationVerifiedItems.of(Set.copyOf(result.verified()),result.resourceNames(),Item::resourceId);
        }catch(RestClientException ex){throw unavailable();}
    }
    static ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");}
}
