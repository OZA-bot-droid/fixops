package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.repository.AssetRepository;
import com.fixops.asset.common.security.AssetAuthorization;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** User-specific batch authorization. The notification key is not a substitute for the user JWT. */
@RestController
@RequestMapping("/internal/notifications/assets")
public class InternalNotificationAssetReadController {
    private final AssetRepository assets;
    private final AssetAuthorization authorization;
    private final String key;
    public InternalNotificationAssetReadController(AssetRepository assets, AssetAuthorization authorization,
        @Value("${ASSET_NOTIFICATION_INTERNAL_KEY:}") String key) {
        this.assets=assets; this.authorization=authorization; this.key=key;
    }
    public record Item(Long resourceId, Long locationId) {}
    public record Check(Long memberId, Long membershipId, Long organizationId, Long complexId, List<Item> items) {}
    public record Result(Long memberId, Long membershipId, Long organizationId, Long complexId, List<Item> verified, Map<String,String> resourceNames) {
        public Result(Long memberId,Long membershipId,Long organizationId,Long complexId,List<Item> verified){
            this(memberId,membershipId,organizationId,complexId,verified,Map.of());
        }
    }
    @PostMapping("/read-check-batch")
    public ResponseEntity<Result> check(
        @RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Notification-Key",required=false) String credential,
        @RequestBody Check request) {
        if(key==null || key.length()<43 || key.startsWith("REPLACE_") || credential==null ||
            !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),credential.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(request==null || !positive(request.memberId()) || !positive(request.membershipId()) ||
            !positive(request.organizationId()) || (request.complexId()!=null&&!positive(request.complexId())) ||
            request.items()==null || request.items().isEmpty() || request.items().size()>100 ||
            request.items().stream().anyMatch(i->i==null||!positive(i.resourceId())||!positive(i.locationId())) ||
            new HashSet<>(request.items()).size()!=request.items().size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");
        var decision=authorization.requireAssetRead(bearer,request.organizationId(),request.complexId());
        if(decision==null||!Boolean.TRUE.equals(decision.allowed())||!"PERSONAL".equals(decision.accountType())||
            !("ADMIN".equals(decision.role())||"TECHNICIAN".equals(decision.role()))||
            !Objects.equals(request.memberId(),decision.memberId())||!Objects.equals(request.membershipId(),decision.membershipId())||
            !Objects.equals(request.organizationId(),decision.organizationId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        var ids=request.items().stream().map(Item::resourceId).distinct().toList();
        var found=new HashSet<Item>();
        var requested=new HashSet<>(request.items());
        var names=new LinkedHashMap<String,String>();
        for(var a:assets.findAllById(ids)) {
            if(Objects.equals(request.organizationId(),a.getOrganizationId())&&Objects.equals(request.complexId(),a.getComplexId())) {
                var item=new Item(a.getId(),a.getLocationId());
                found.add(item);
                if(requested.contains(item)&&a.getName()!=null&&!a.getName().isBlank()&&a.getName().length()<=500)
                    names.put(Long.toString(a.getId()),a.getName());
            }
        }
        var verified=request.items().stream().filter(found::contains).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(
            decision.memberId(),decision.membershipId(),request.organizationId(),request.complexId(),verified,Map.copyOf(names)));
    }
    private static boolean positive(Long id){return id!=null&&id>0;}
}
