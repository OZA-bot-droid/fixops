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
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/** Reuses Asset's current user-domain authorization, not just event source existence. */
@Component
class NotificationV4AssetBatchClient {
    record Item(Long resourceId,Long locationId) {}
    record Check(Long memberId,Long membershipId,Long organizationId,Long complexId,List<Item> items) {}
    record Result(Long memberId,Long membershipId,Long organizationId,Long complexId,List<Item> verified,Map<String,String> resourceNames) {
        Result(Long memberId,Long membershipId,Long organizationId,Long complexId,List<Item> verified){this(memberId,membershipId,organizationId,complexId,verified,Map.of());}
    }
    private final RestClient client;
    private final String key;
    NotificationV4AssetBatchClient(@Value("${ASSET_SERVICE_URL:http://127.0.0.1:8082}") String url,
        @Value("${ASSET_NOTIFICATION_INTERNAL_KEY:}") String key) {
        this.key=key;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    Set<Item> verify(String bearer,NotificationV4CandidateInbox.Scope scope,List<Item> items) {
        if(items.isEmpty())return Set.of();
        if(items.size()>100||new HashSet<>(items).size()!=items.size())throw new IllegalArgumentException("INVALID_NOTIFICATION_BATCH");
        if(key==null||key.length()<43||key.startsWith("REPLACE_"))throw unavailable();
        if(bearer==null||!bearer.startsWith("Bearer "))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        var request=new Check(scope.memberId(),scope.membershipId(),scope.organizationId(),scope.selectedComplexId(),items);
        try {
            var result=client.post().uri("/internal/notifications/assets/read-check-batch")
                .header("Authorization",bearer).header("X-FixOps-Notification-Key",key).body(request)
                .retrieve().onStatus(status->status.value()!=200&&!status.isError(),(req,res)->{throw unavailable();})
                .body(Result.class);
            return validated(request,result);
        } catch(RestClientResponseException ex) {
            if(ex.getStatusCode().value()==403)return Set.of();
            // 401 can be either a bad internal key or a revoked JWT. Never silently hide it.
            throw unavailable();
        } catch(RestClientException ex) {throw unavailable();}
    }
    static Set<Item> validated(Check expected,Result actual) {
        if(actual==null||!Objects.equals(expected.memberId(),actual.memberId())||
            !Objects.equals(expected.membershipId(),actual.membershipId())||!Objects.equals(expected.organizationId(),actual.organizationId())||
            !Objects.equals(expected.complexId(),actual.complexId())||actual.verified()==null||
            actual.verified().stream().anyMatch(Objects::isNull)||new HashSet<>(actual.verified()).size()!=actual.verified().size()||
            !new HashSet<>(expected.items()).containsAll(actual.verified()))throw unavailable();
        return NotificationVerifiedItems.of(Set.copyOf(actual.verified()),actual.resourceNames(),Item::resourceId);
    }
    static ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");}
}
