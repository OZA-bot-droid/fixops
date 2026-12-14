package com.fixops.asset.location.controller;

import com.fixops.asset.location.repository.LocationRepository;
import com.fixops.asset.location.entity.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/internal/member/units")
public class InternalUnitController {
    private final LocationRepository locations;
    private final String secret;
    public InternalUnitController(LocationRepository locations,@Value("${fixops.internal.member-unit-key:}") String secret){
        this.locations=locations;this.secret=secret;
    }
    public record Resolve(long organizationId,long complexId,String buildingNo,String unitNo){}
    @PostMapping("/resolve")
    @Transactional(readOnly=true)
    public Map<String,Object> resolve(@RequestHeader(value="Authorization",required=false) String authorization,@RequestBody Resolve req){
        if(secret.length()<43||authorization==null||!MessageDigest.isEqual(("Bearer "+secret).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(req.organizationId()<=0||req.complexId()<=0||req.buildingNo()==null||req.unitNo()==null||req.buildingNo().isBlank()||req.unitNo().isBlank()||req.buildingNo().length()>40||req.unitNo().length()>40)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        var matches=locations.findAllByOrganizationIdAndComplexIdOrderById(req.organizationId(),req.complexId()).stream()
            .filter(u->u.getLocationType()==LocationType.UNIT&&u.getStatus()==LocationStatus.ACTIVE&&req.unitNo().equals(u.getCode()))
            .filter(u->{var b=u.getParent();if(b==null||b.getLocationType()!=LocationType.BUILDING||b.getStatus()!=LocationStatus.ACTIVE||!req.buildingNo().equals(b.getCode())||!b.getOrganizationId().equals(req.organizationId())||!Long.valueOf(req.complexId()).equals(b.getComplexId()))return false;
                var root=b.getParent();return root!=null&&root.getLocationType()==LocationType.COMPLEX&&root.getStatus()==LocationStatus.ACTIVE&&root.getOrganizationId().equals(req.organizationId())&&Long.valueOf(req.complexId()).equals(root.getComplexId());})
            .limit(2).toList();
        if(matches.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        if(matches.size()!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");
        return Map.of("locationId",matches.getFirst().getId(),"organizationId",req.organizationId(),"complexId",req.complexId(),"locationType","UNIT");
    }
    // Only the existing Member-to-Asset credential may obtain this minimal directory.
    // No roster, occupants, asset details or location display names are returned.
    public record DirectUnit(Long locationId,String buildingNo,String unitNo){}
    public record DirectUnits(Long organizationId,Long complexId,java.util.List<DirectUnit> units){}
    @GetMapping("/direct-options")
    @Transactional(readOnly=true)
    public DirectUnits directOptions(@RequestHeader(value="Authorization",required=false) String authorization,
            @RequestParam long organizationId,@RequestParam long complexId){
        if(secret.length()<43||authorization==null||!MessageDigest.isEqual(("Bearer "+secret).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(organizationId<=0||complexId<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        var all=locations.findAllByOrganizationIdAndComplexIdOrderById(organizationId,complexId);
        // Do not silently truncate a directory; oversized sites need paginated retrieval.
        if(all.size()>15000)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");
        var buildingCounts=new java.util.HashMap<String,Integer>();
        for(var b:all){
            if(b.getLocationType()!=LocationType.BUILDING||b.getStatus()!=LocationStatus.ACTIVE||!validDirectCode(b.getCode()))continue;
            var root=b.getParent();
            if(root==null||root.getLocationType()!=LocationType.COMPLEX||root.getStatus()!=LocationStatus.ACTIVE||root.getParentId()!=null||!Long.valueOf(organizationId).equals(root.getOrganizationId())||!Long.valueOf(complexId).equals(root.getComplexId()))continue;
            buildingCounts.merge(b.getCode(),1,Integer::sum);
        }
        record Pair(String building,String unit){}
        var matches=new java.util.LinkedHashMap<Pair,DirectUnit>();
        var duplicates=new java.util.HashSet<Pair>();
        for(var u:all){
            if(u.getLocationType()!=LocationType.UNIT||u.getStatus()!=LocationStatus.ACTIVE||!validDirectCode(u.getCode()))continue;
            var b=u.getParent();
            if(b==null||b.getLocationType()!=LocationType.BUILDING||b.getStatus()!=LocationStatus.ACTIVE||!Long.valueOf(organizationId).equals(b.getOrganizationId())||!Long.valueOf(complexId).equals(b.getComplexId())||buildingCounts.getOrDefault(b.getCode(),0)!=1)continue;
            var root=b.getParent();
            if(root==null||root.getLocationType()!=LocationType.COMPLEX||root.getStatus()!=LocationStatus.ACTIVE||root.getParentId()!=null||!Long.valueOf(organizationId).equals(root.getOrganizationId())||!Long.valueOf(complexId).equals(root.getComplexId()))continue;
            var pair=new Pair(b.getCode(),u.getCode());
            if(matches.putIfAbsent(pair,new DirectUnit(u.getId(),pair.building(),pair.unit()))!=null)duplicates.add(pair);
        }
        duplicates.forEach(matches::remove);
        if(matches.size()>5000)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");
        return new DirectUnits(organizationId,complexId,java.util.List.copyOf(matches.values()));
    }
    public record ReportTarget(Long organizationId,Long complexId,Long locationId,String locationType){}
    @GetMapping("/report-target")
    @Transactional(readOnly=true)
    public ReportTarget reportTarget(@RequestHeader(value="Authorization",required=false) String authorization,
            @RequestParam long organizationId,@RequestParam long complexId,@RequestParam long locationId){
        if(secret.length()<43||authorization==null||!MessageDigest.isEqual(("Bearer "+secret).getBytes(StandardCharsets.UTF_8),authorization.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(organizationId<=0||complexId<=0||locationId<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        var target=locations.findByIdAndOrganizationIdAndComplexId(locationId,organizationId,complexId)
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND"));
        if(target.getLocationType()!=LocationType.UNIT && target.getLocationType()!=LocationType.COMMON_AREA
                && target.getLocationType()!=LocationType.BUILDING && target.getLocationType()!=LocationType.COMPLEX)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        var seen=new java.util.HashSet<Long>();
        Location node=target;
        while(node!=null){
            if(!seen.add(node.getId())||node.getStatus()!=LocationStatus.ACTIVE
                ||!Long.valueOf(organizationId).equals(node.getOrganizationId())
                ||!Long.valueOf(complexId).equals(node.getComplexId()))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
            var parent=node.getParent();
            if(parent==null){
                if(node.getLocationType()!=LocationType.COMPLEX||node.getParentId()!=null)
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
            }else if(!parent.getLocationType().canContain(node.getLocationType()))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
            node=parent;
        }
        return new ReportTarget(organizationId,complexId,locationId,target.getLocationType().name());
    }
    private static boolean validDirectCode(String value){
        return value!=null&&!value.isBlank()&&value.length()<=40&&value.equals(value.trim());
    }

}
