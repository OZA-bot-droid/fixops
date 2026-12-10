package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.repository.AssetRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Narrow, read-only source resource verification. Not a recipient authorization endpoint. */
@RestController
@RequestMapping("/internal/notifications/assets")
public class InternalNotificationAssetController {
    private final AssetRepository assets;
    private final String key;

    public InternalNotificationAssetController(AssetRepository assets,
        @Value("${ASSET_NOTIFICATION_INTERNAL_KEY:}") String key){
        this.assets=assets;this.key=key;
    }

    public record Check(Long resourceId,Long organizationId,Long complexId,Long locationId){}
    public record Verified(Long resourceId,Long organizationId,Long complexId,Long locationId){}

    @PostMapping("/check")
    @Transactional(readOnly=true)
    public Verified check(@RequestHeader(value="Authorization",required=false) String authorization,
                          @RequestBody Check request){
        if(key.length()<43||authorization==null||!MessageDigest.isEqual(
            ("Bearer "+key).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(request==null||!positive(request.resourceId())||!positive(request.organizationId())
            ||(request.complexId()!=null&&!positive(request.complexId()))||!positive(request.locationId()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_SCOPE");
        var found=request.complexId()==null
            ?assets.findByIdAndOrganizationIdAndComplexIdIsNull(request.resourceId(),request.organizationId())
            :assets.findByIdAndOrganizationIdAndComplexId(request.resourceId(),request.organizationId(),request.complexId());
        var asset=found.orElseThrow(InternalNotificationAssetController::notFound);
        if(!Objects.equals(asset.getId(),request.resourceId())||!Objects.equals(asset.getOrganizationId(),request.organizationId())
            ||!Objects.equals(asset.getComplexId(),request.complexId())||!Objects.equals(asset.getLocationId(),request.locationId()))
            throw notFound();
        return new Verified(asset.getId(),asset.getOrganizationId(),asset.getComplexId(),asset.getLocationId());
    }
    private static boolean positive(Long id){return id!=null&&id>0;}
    private static ResponseStatusException notFound(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
}
