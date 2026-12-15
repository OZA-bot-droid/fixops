package com.fixops.member.web;

import jakarta.validation.Valid;
import com.fixops.member.service.AdminPermissionPolicy;
import com.fixops.member.service.ServicePermissionPolicy;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@RestController
@RequestMapping("/internal/authorization")
public class InternalAuthorizationController {
    private final JdbcTemplate db;
    @org.springframework.beans.factory.annotation.Autowired
    private com.fixops.member.service.HouseholdAuthorizationService households;
    @org.springframework.beans.factory.annotation.Autowired
    private com.fixops.member.service.AssetUnitClient assetUnits;
    private final Map<String,String> keys;
    public InternalAuthorizationController(JdbcTemplate db,
        @Value("${fixops.internal.asset-authz-key:}") String asset,
        @Value("${fixops.internal.workorder-authz-key:}") String workorder,
        @Value("${fixops.internal.inventory-authz-key:}") String inventory,
        @Value("${fixops.internal.ai-authz-key:}") String ai){
        this.db=db;this.keys=Map.of("asset",asset,"workorder",workorder,"inventory",inventory,"ai",ai);
    }
    private Map<String,Object> householdDecision(String service,long member,Scope scope,JwtAuthenticationToken token){
        if(!Set.of("asset","workorder").contains(service))throw denied();
        Object raw=token.getToken().getClaims().get("occupancy_version");
        if(!(raw instanceof Integer || raw instanceof Long))throw denied();
        long version=((Number)raw).longValue();
        UUID sid;
        try{sid=UUID.fromString(token.getToken().getClaimAsString("sid"));}catch(IllegalArgumentException|NullPointerException e){throw denied();}
        if("ai".equals(service)){
            if(scope.locationId()!=null)throw denied();
            var chat=households.requireAiChat(member,sid,version,scope.organizationId(),scope.complexId(),assetUnits);
            return Api.ok(Map.of("memberId",member,"membershipId",chat.membershipId(),"organizationId",chat.organizationId(),"organizationKind","BUILDING","role","USER","allowed",true,"accountType","HOUSEHOLD","occupancyVersion",chat.occupancyVersion(),"complexId",chat.complexId()));
        }
        var h="workorder".equals(service)
            ? households.requireReportTarget(member,sid,version,scope.organizationId(),scope.complexId(),scope.locationId(),assetUnits)
            : households.requireResource(member,sid,version,scope.organizationId(),scope.complexId(),scope.locationId());
        return Api.ok(Map.ofEntries(
            Map.entry("memberId",member),Map.entry("membershipId",h.membershipId()),
            Map.entry("organizationId",h.organizationId()),Map.entry("organizationKind","BUILDING"),
            Map.entry("role","USER"),Map.entry("allowed",true),Map.entry("accountType","HOUSEHOLD"),
            Map.entry("occupancyVersion",h.occupancyVersion()),Map.entry("complexId",h.complexId()),
            Map.entry("locationId",scope.locationId()),Map.entry("homeLocationId",h.locationId())));
    }
    public record Scope(@NotNull @Positive Long organizationId,@Positive Long complexId,@Positive Long locationId){}
    private ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private void requireServiceKey(String service,String credential){
        String expected=service==null?"":keys.getOrDefault(service,"");
        if(expected.length()<43||credential==null||!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),credential.getBytes(StandardCharsets.UTF_8)))
            throw denied();
    }

    public record PermissionScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotNull @Size(min=1,max=16) List<@NotBlank @Size(max=64) String> permissionCodes){}

    // ADMIN-only operation contract. Non-admin workflows retain their existing scoped checks.
    // A denial here must never trigger a fallback to the legacy membership-only endpoint.
    @PostMapping("/permissions/check")
    public ResponseEntity<Map<String,Object>> checkPermissions(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody PermissionScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        if(scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||token==null)throw denied();
        if(!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||token.getToken().hasClaim("occupancy_version"))throw denied();
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        ServicePermissionPolicy.require(service,scope.permissionCodes());
        var permissions=List.copyOf(scope.permissionCodes());
        var decision=AdminPermissionPolicy.requireBatch(db,scope.organizationId(),member,scope.complexId(),permissions);
        var result=new LinkedHashMap<String,Object>();
        result.put("allowed",true);
        result.put("memberId",member);
        result.put("membershipId",decision.membershipId());
        result.put("organizationId",scope.organizationId());
        result.put("complexId",scope.complexId());
        result.put("organizationKind",decision.organizationKind());
        result.put("role","ADMIN");
        result.put("adminKind",decision.adminKind());
        result.put("accountType","PERSONAL");
        result.put("permissionCodes",permissions);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    public record AiDocumentScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotBlank @Size(max=64) String permissionCode){}

    // Document grants are organization-wide; the actual document data scope is not.
    @PostMapping("/ai-document/check")
    public ResponseEntity<Map<String,Object>> checkAiDocument(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody AiDocumentScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        if(!"ai".equals(service)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.permissionCode()==null
            ||!Set.of("AI_DOCUMENT_READ","AI_DOCUMENT_WRITE").contains(scope.permissionCode()))throw denied();
        var grant=checkPermissions(service,credential,new PermissionScope(scope.organizationId(),null,List.of(scope.permissionCode())),token);
        if(grant.getBody()==null||!(grant.getBody().get("data") instanceof Map<?,?> data))throw denied();
        if("BUILDING".equals(data.get("organizationKind"))){
            if(scope.complexId()==null)throw denied();
            boolean allowed=Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from member_complex_access a
                  join organization_members om on om.id=a.organization_member_id and om.status='ACTIVE' and om.role='ADMIN'
                  join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                  join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                  where a.organization_member_id=? and om.organization_id=? and a.complex_id=?
                    and a.status='ACTIVE' and a.access_scope='ADMIN')
                """,Boolean.class,data.get("membershipId"),scope.organizationId(),scope.complexId()));
            if(!allowed)throw denied();
        }else if(!"FACTORY".equals(data.get("organizationKind"))||scope.complexId()!=null)throw denied();
        var result=new LinkedHashMap<String,Object>();
        data.forEach((k,v)->result.put((String)k,v));
        result.put("complexId",scope.complexId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    public record AssetOperationScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotBlank @Size(max=64) String operation){}

    public record AssetReportReadScope(@NotNull @Positive Long organizationId,@NotNull @Positive Long complexId,
        @NotBlank @Size(max=64) String operation){}

    /** Read-only 신고 화면 조회: 활성 조직 USER와 현재 거주 중인 HOUSEHOLD를 단지 범위로 확인한다. */
    @PostMapping("/asset-report-read/check")
    public ResponseEntity<Map<String,Object>> checkAssetReportRead(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody AssetReportReadScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        if(!"asset".equals(service)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||scope.complexId()==null||scope.complexId()<=0||token==null
            ||!Set.of("REPORT_CATEGORIES_READ","PUBLIC_FACILITY_CATEGORIES_READ","REPORT_OPTIONS_READ").contains(scope.operation()))
            throw denied();

        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        Object accountType=token.getToken().getClaims().getOrDefault("account_type","PERSONAL");
        var result=new LinkedHashMap<String,Object>();

        if("HOUSEHOLD".equals(accountType)){
            // 세대 계정은 세션의 현재 점유 단지가 요청 단지와 일치하는 경우에만 신고 조회를 허용한다.
            Object raw=token.getToken().getClaims().get("occupancy_version");
            if(!(raw instanceof Integer||raw instanceof Long))throw denied();
            UUID sid;
            try{sid=UUID.fromString(token.getToken().getClaimAsString("sid"));}
            catch(IllegalArgumentException|NullPointerException e){throw denied();}
            var household=households.requireSession(member,sid,((Number)raw).longValue());
            if(household.organizationId()!=scope.organizationId()||household.complexId()!=scope.complexId())throw denied();
            result.put("memberId",member);result.put("membershipId",household.membershipId());
            result.put("organizationId",scope.organizationId());result.put("complexId",scope.complexId());
            result.put("organizationKind","BUILDING");result.put("role","USER");
            result.put("accountType","HOUSEHOLD");result.put("occupancyVersion",household.occupancyVersion());
        }else{
            // 개인 계정은 활성 BUILDING 조직·단지의 구성원일 때만 신고용 조회를 허용한다.
            if(!"PERSONAL".equals(accountType)||token.getToken().hasClaim("occupancy_version"))throw denied();
            var rows=db.queryForList("""
                select om.id,om.role,o.kind from organization_members om
                join organizations o on o.id=om.organization_id and o.status='ACTIVE' and o.kind='BUILDING'
                join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                join complex_managements cm on cm.organization_id=o.id and cm.complex_id=? and cm.status='ACTIVE'
                join apartment_complexes c on c.id=cm.complex_id and c.verification_status='VERIFIED'
                where om.organization_id=? and om.member_id=? and om.status='ACTIVE'
                """,scope.complexId(),scope.organizationId(),member);
            if(rows.size()!=1)throw denied();
            var row=rows.getFirst();
            String role=(String)row.get("role");
            boolean publicCategories="PUBLIC_FACILITY_CATEGORIES_READ".equals(scope.operation());
            if("USER".equals(role)){
                // 일반 USER는 신고 조회만 허용하며 설비·위치 관리 권한은 부여하지 않는다.
            }else if(publicCategories&&"TECHNICIAN".equals(role)){
                boolean assigned=Boolean.TRUE.equals(db.queryForObject("""
                    select exists(select 1 from member_complex_access a
                    where a.organization_member_id=? and a.complex_id=? and a.access_scope='TECHNICIAN' and a.status='ACTIVE')
                    """,Boolean.class,row.get("id"),scope.complexId()));
                if(!assigned)throw denied();
            }else if(publicCategories&&"ADMIN".equals(role)){
                var admin=AdminPermissionPolicy.requireBatch(db,scope.organizationId(),member,scope.complexId(),List.of("ASSET_READ"));
                result.put("adminKind",admin.adminKind());
            }else throw denied();
            result.put("memberId",member);result.put("membershipId",row.get("id"));
            result.put("organizationId",scope.organizationId());result.put("complexId",scope.complexId());
            result.put("organizationKind",row.get("kind"));result.put("role",role);result.put("accountType","PERSONAL");
        }
        result.put("allowed",true);result.put("operation",scope.operation());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    /** The service chooses an operation, never a role. Role and scope come from live membership. */
    @PostMapping("/asset-operation/check")
    public ResponseEntity<Map<String,Object>> checkAssetOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody AssetOperationScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        boolean aiAssetRead = "ai".equals(service) && scope!=null && "ASSET_READ".equals(scope.operation());
        if((!"asset".equals(service)&&!aiAssetRead)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.operation()==null||token==null
            ||!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||token.getToken().hasClaim("occupancy_version"))throw denied();
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        long org=scope.organizationId();
        Long complex=scope.complexId();
        String operation=scope.operation();
        List<String> permissions=switch(operation){
            case "LOCATION_READ","LOCATION_WRITE","ASSET_READ","ASSET_WRITE" -> List.of(operation);
            case "LOCATION_STATUS_WRITE" -> List.of("LOCATION_WRITE","ASSET_WRITE");
            case "CATEGORY_WRITE" -> List.of();
            default -> throw denied();
        };
        var result=new LinkedHashMap<String,Object>();
        result.put("allowed",true);result.put("memberId",member);result.put("organizationId",org);
        result.put("complexId",complex);result.put("accountType","PERSONAL");result.put("operation",operation);
        if("CATEGORY_WRITE".equals(operation)){
            if(complex!=null)throw denied();
            // Organization-wide category changes have no complex-scoped delegation.
            var rows=db.queryForList("""
                select om.id,o.kind from organization_members om
                join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                join organization_admin_owners own on own.organization_id=o.id and own.owner_member_id=om.member_id
                where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
                  and o.kind in ('BUILDING','FACTORY')
                """,org,member);
            if(rows.size()!=1)throw denied();
            result.put("membershipId",rows.getFirst().get("id"));result.put("organizationKind",rows.getFirst().get("kind"));
            result.put("role","ADMIN");result.put("adminKind","OWNER");
        }else{
            if(!aiAssetRead) ServicePermissionPolicy.require(service,permissions);
            // Only explicitly read-only operations can be used by technicians.
            // The technician query is a positive, live role+scope decision, not a retry after an ADMIN denial.
            List<Map<String,Object>> technicians=List.of();
            if(Set.of("LOCATION_READ","ASSET_READ").contains(operation)){
                technicians=db.queryForList("""
                    select om.id,o.kind from organization_members om
                    join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                    join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                    where om.organization_id=? and om.member_id=? and om.role='TECHNICIAN' and om.status='ACTIVE'
                    and ((o.kind='FACTORY' and cast(? as bigint) is null) or
                      (o.kind='BUILDING' and exists(select 1 from member_complex_access a
                        join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=o.id and cm.status='ACTIVE'
                        join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                        where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN')))
                    """,org,member,complex,complex);
            }
            if(technicians.size()>1)throw denied();
            if(technicians.size()==1){
                result.put("membershipId",technicians.getFirst().get("id"));
                result.put("organizationKind",technicians.getFirst().get("kind"));result.put("role","TECHNICIAN");
            }else{
                var d=AdminPermissionPolicy.requireBatch(db,org,member,complex,permissions);
                if("STATISTICS_AUDIT_READ".equals(operation)&&!"OWNER".equals(d.adminKind()))throw denied();
                result.put("membershipId",d.membershipId());result.put("organizationKind",d.organizationKind());
                result.put("role","ADMIN");result.put("adminKind",d.adminKind());
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    public record InventoryOperationScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotBlank @Size(max=64) String operation){}

    /** The service chooses an operation, never a role. Role and scope come from live membership. */
    @PostMapping("/inventory-operation/check")
    public ResponseEntity<Map<String,Object>> checkInventoryOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody InventoryOperationScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        boolean workOrderCheck = "workorder".equals(service) && scope!=null && "STOCK_USAGE_CHECK".equals(scope.operation());
        boolean aiReadCheck = "ai".equals(service) && scope!=null && "PART_READ".equals(scope.operation());
        if((!"inventory".equals(service)&&!workOrderCheck&&!aiReadCheck)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.operation()==null||token==null
            ||!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||token.getToken().hasClaim("occupancy_version"))throw denied();
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        long org=scope.organizationId();
        Long complex=scope.complexId();
        String operation=scope.operation();
        if(!workOrderCheck && "STOCK_USAGE_CHECK".equals(operation))throw denied();
        List<String> permissions=switch(operation){
            case "PART_READ","PART_WRITE","STOCK_READ","STOCK_WRITE",
                 "PART_REQUEST_READ","PART_REQUEST_WRITE","PART_REQUEST_APPROVE" -> List.of(operation);
            case "PART_REQUEST_APPROVE_CHANGE" -> List.of("PART_REQUEST_APPROVE","PART_WRITE");
            case "STOCK_USAGE","STOCK_USAGE_CHECK" -> List.of("STOCK_WRITE");
            case "PART_DEACTIVATE" -> List.of("PART_WRITE");
            default -> throw denied();
        };
        var result=new LinkedHashMap<String,Object>();
        result.put("allowed",true);result.put("memberId",member);result.put("organizationId",org);
        result.put("complexId",complex);result.put("accountType","PERSONAL");result.put("operation",operation);
            ServicePermissionPolicy.require("inventory",permissions);
            // Only explicitly permitted operations can be used by technicians.
            // The technician query is a positive, live role+scope decision, not a retry after an ADMIN denial.
            List<Map<String,Object>> technicians=List.of();
            if(Set.of("PART_READ","STOCK_READ","STOCK_USAGE","STOCK_USAGE_CHECK","PART_DEACTIVATE","PART_REQUEST_READ","PART_REQUEST_WRITE").contains(operation)){
                technicians=db.queryForList("""
                    select om.id,o.kind from organization_members om
                    join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                    join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                    where om.organization_id=? and om.member_id=? and om.role='TECHNICIAN' and om.status='ACTIVE'
                    and ((o.kind='FACTORY' and cast(? as bigint) is null) or
                      (o.kind='BUILDING' and exists(select 1 from member_complex_access a
                        join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=o.id and cm.status='ACTIVE'
                        join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                        where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN')))
                    """,org,member,complex,complex);
            }
            if(technicians.size()>1)throw denied();
            if(technicians.size()==1){
                result.put("membershipId",technicians.getFirst().get("id"));
                result.put("organizationKind",technicians.getFirst().get("kind"));result.put("role","TECHNICIAN");
            }else{
                // Inventory grants are organization-scoped. A supplied UI complex is
                // context only, but must still be a verified active complex of this organization.
                var d=AdminPermissionPolicy.requireBatch(db,org,member,null,permissions);
                if(workOrderCheck && "BUILDING".equals(d.organizationKind()) && complex==null)throw denied();
                if(complex!=null){
                    if(!"BUILDING".equals(d.organizationKind()) || !Boolean.TRUE.equals(db.queryForObject("""
                        select exists(select 1 from complex_managements cm
                          join apartment_complexes c on c.id=cm.complex_id and c.verification_status='VERIFIED'
                          where cm.organization_id=? and cm.complex_id=? and cm.status='ACTIVE')
                        """,Boolean.class,org,complex)))throw denied();
                }
                result.put("membershipId",d.membershipId());result.put("organizationKind",d.organizationKind());
                result.put("role","ADMIN");result.put("adminKind",d.adminKind());
            }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    public record ReportOperationScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotBlank @Size(max=64) String operation){}

    /** The service chooses an operation, never a role. Role and scope come from live membership. */
    @PostMapping("/report-operation/check")
    public ResponseEntity<Map<String,Object>> checkReportOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody ReportOperationScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        if(!"workorder".equals(service)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.operation()==null||token==null
            ||!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||token.getToken().hasClaim("occupancy_version"))throw denied();
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        long org=scope.organizationId();
        Long complex=scope.complexId();
        String operation=scope.operation();
        List<String> permissions=switch(operation){
            case "REPORT_READ","REPORT_MANAGE" -> List.of(operation);
            default -> throw denied();
        };
        var result=new LinkedHashMap<String,Object>();
        result.put("allowed",true);result.put("memberId",member);result.put("organizationId",org);
        result.put("complexId",complex);result.put("accountType","PERSONAL");result.put("operation",operation);
            ServicePermissionPolicy.require(service,permissions);
            // Only explicitly read-only operations can be used by technicians.
            // The technician query is a positive, live role+scope decision, not a retry after an ADMIN denial.
            List<Map<String,Object>> technicians=List.of();
            if("REPORT_READ".equals(operation)){
                technicians=db.queryForList("""
                    select om.id,o.kind from organization_members om
                    join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                    join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                    where om.organization_id=? and om.member_id=? and om.role='TECHNICIAN' and om.status='ACTIVE'
                    and ((o.kind='FACTORY' and cast(? as bigint) is null) or
                      (o.kind='BUILDING' and exists(select 1 from member_complex_access a
                        join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=o.id and cm.status='ACTIVE'
                        join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                        where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN')))
                    """,org,member,complex,complex);
            }
            if(technicians.size()>1)throw denied();
            if(technicians.size()==1){
                result.put("membershipId",technicians.getFirst().get("id"));
                result.put("organizationKind",technicians.getFirst().get("kind"));result.put("role","TECHNICIAN");
            }else{
                var d=AdminPermissionPolicy.requireBatch(db,org,member,complex,permissions);
                result.put("membershipId",d.membershipId());result.put("organizationKind",d.organizationKind());
                result.put("role","ADMIN");result.put("adminKind",d.adminKind());
            }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    public record WorkOrderOperationScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @NotBlank @Size(max=64) String operation){}

    /** The service chooses an operation, never a role. Role and scope come from live membership. */
    @PostMapping("/workorder-operation/check")
    public ResponseEntity<Map<String,Object>> checkWorkOrderOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody WorkOrderOperationScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        boolean aiReadCheck = "ai".equals(service) && scope!=null
            && Set.of("WORKORDER_READ","WORKORDER_ADMIN_READ").contains(scope.operation()==null?"":scope.operation());
        if((!"workorder".equals(service)&&!aiReadCheck)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||scope.operation()==null||token==null
            ||!"PERSONAL".equals(token.getToken().getClaims().getOrDefault("account_type","PERSONAL"))
            ||token.getToken().hasClaim("occupancy_version"))throw denied();
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        long org=scope.organizationId();
        Long complex=scope.complexId();
        String operation=scope.operation();
        List<String> permissions=switch(operation){
            case "WORKORDER_READ","WORKORDER_ADMIN_READ" -> List.of("WORKORDER_READ");
            case "STATISTICS_READ", "STATISTICS_AUDIT_READ" -> List.of("STATISTICS_READ");
            case "WORKORDER_CREATE" -> List.of("WORKORDER_WRITE");
            case "WORKORDER_CREATE_FROM_REPORT" -> List.of("WORKORDER_WRITE","REPORT_MANAGE");
            case "WORKORDER_START", "WORKORDER_ADMIN_STATUS" -> List.of("WORKORDER_WRITE");
            case "WORKORDER_COMPLETE" -> List.of("WORKORDER_APPROVE");
            default -> throw denied();
        };
        var result=new LinkedHashMap<String,Object>();
        result.put("allowed",true);result.put("memberId",member);result.put("organizationId",org);
        result.put("complexId",complex);result.put("accountType","PERSONAL");result.put("operation",operation);
            // AI may only recheck the two exact read operations admitted above.
            // WORKORDER_READ for a technician is a scope decision, not an assignment decision.
            if(!aiReadCheck) ServicePermissionPolicy.require(service,permissions);
            // Preserve existing technician create/self-assignment and assigned-work reads.
            // The technician query is a positive, live role+scope decision, not a retry after an ADMIN denial.
            List<Map<String,Object>> technicians=List.of();
            if(Set.of("WORKORDER_READ","WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_START","WORKORDER_COMPLETE").contains(operation)){
                technicians=db.queryForList("""
                    select om.id,o.kind from organization_members om
                    join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                    join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                    where om.organization_id=? and om.member_id=? and om.role='TECHNICIAN' and om.status='ACTIVE'
                    and ((o.kind='FACTORY' and cast(? as bigint) is null) or
                      (o.kind='BUILDING' and exists(select 1 from member_complex_access a
                        join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=o.id and cm.status='ACTIVE'
                        join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                        where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN')))
                    """,org,member,complex,complex);
            }
            if(technicians.size()>1)throw denied();
            if(technicians.size()==1){
                result.put("membershipId",technicians.getFirst().get("id"));
                result.put("organizationKind",technicians.getFirst().get("kind"));result.put("role","TECHNICIAN");
            }else{
                var d=AdminPermissionPolicy.requireBatch(db,org,member,complex,permissions);
                if("STATISTICS_AUDIT_READ".equals(operation)&&!"OWNER".equals(d.adminKind()))throw denied();
                result.put("membershipId",d.membershipId());result.put("organizationKind",d.organizationKind());
                result.put("role","ADMIN");result.put("adminKind",d.adminKind());
            }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    @PostMapping("/check")
    public Map<String,Object> check(@RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody Scope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        long member=Long.parseLong(token.getName());
        Object accountType=token.getToken().getClaims().getOrDefault("account_type","PERSONAL");
        if("HOUSEHOLD".equals(accountType)) {
            // Service-specific household admission remains restricted below.
            return householdDecision(service,member,scope,token);
        }
        if(!"PERSONAL".equals(accountType)||token.getToken().hasClaim("occupancy_version"))throw denied();
        var rows=db.queryForList("""
            select om.id,om.role,o.kind from organization_members om
            join organizations o on o.id=om.organization_id
            join members m on m.id=om.member_id
            where om.member_id=? and om.organization_id=? and om.status='ACTIVE' and o.status='ACTIVE' and m.email_verified=true and m.account_type='PERSONAL' and not m.platform_admin
            """,member,scope.organizationId());
        if(rows.size()!=1)throw denied();
        var row=rows.getFirst();long membership=((Number)row.get("id")).longValue();
        String role=(String)row.get("role");
        if(!Set.of("ADMIN","TECHNICIAN","USER").contains(role))throw denied();
        // Legacy membership-only contract cannot authorize delegated administrators.
        // Replace this gate only when operation-specific clients are migrated.
        if("ADMIN".equals(role))com.fixops.member.service.AdminPermissionPolicy.requireOwner(db,scope.organizationId(),member);
        if("BUILDING".equals(row.get("kind"))){
            // A personal account can never acquire residential access from a roster or a legacy link.
            if(!Set.of("ADMIN","TECHNICIAN").contains(role)||scope.complexId()==null)throw denied();
            boolean allowed=Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from member_complex_access a
                join complex_managements cm on cm.complex_id=a.complex_id and cm.status='ACTIVE'
                join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                where a.organization_member_id=? and a.complex_id=? and cm.organization_id=? and a.status='ACTIVE' and a.access_scope=?)
                """,Boolean.class,membership,scope.complexId(),scope.organizationId(),role));
            if(!allowed)throw denied();
        }else if(!"FACTORY".equals(row.get("kind"))||scope.complexId()!=null)throw denied();
        // This proves membership scope only; callers must check operation, assignment and resource ownership.
        return Api.ok(Map.of("memberId",member,"membershipId",membership,"organizationId",scope.organizationId(),"organizationKind",row.get("kind"),"role",role,"allowed",true,"accountType","PERSONAL"));
    }

    public record AssignmentScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
                                  @NotNull @Positive Long technicianId){}
    @PostMapping("/assignment-target")
    public Map<String,Object> assignmentTarget(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody AssignmentScope scope,JwtAuthenticationToken token){
        if(!"workorder".equals(service))throw denied();
        var actor=check(service,credential,new Scope(scope.organizationId(),scope.complexId(),null),token);
        if(!(actor.get("data") instanceof Map<?,?> data)||!"ADMIN".equals(data.get("role")))throw denied();
        requireEligibleAssignmentTarget(scope);
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("allowed",true);
        result.put("technicianId",scope.technicianId());
        result.put("organizationId",scope.organizationId());
        result.put("complexId",scope.complexId());
        return Api.ok(result);
    }

    // Authorize the actor and eligible target in one service request. Legacy owner-only endpoint stays separate.
    @PostMapping("/assignment-operation/check")
    public ResponseEntity<Map<String,Object>> checkAssignmentOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody AssignmentScope scope,JwtAuthenticationToken token){
        if(!"workorder".equals(service)||scope==null||scope.technicianId()==null||scope.technicianId()<=0)throw denied();
        var actor=checkPermissions(service,credential,new PermissionScope(scope.organizationId(),scope.complexId(),List.of("WORKORDER_ASSIGN")),token);
        if(actor.getBody()==null||!(actor.getBody().get("data") instanceof Map<?,?> data))throw denied();
        requireEligibleAssignmentTarget(scope);
        var result=new LinkedHashMap<String,Object>();
        data.forEach((k,v)->result.put((String)k,v));
        result.put("technicianId",scope.technicianId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    private void requireEligibleAssignmentTarget(AssignmentScope scope){
        boolean eligible=Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified=true and not m.platform_admin
            where om.member_id=? and om.organization_id=? and om.status='ACTIVE' and om.role='TECHNICIAN'
            and ((o.kind='FACTORY' and cast(? as bigint) is null) or
              (o.kind='BUILDING' and exists(
                select 1 from member_complex_access a
                join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN'
              ))))
            """,Boolean.class,scope.technicianId(),scope.organizationId(),scope.complexId(),scope.complexId()));
        if(!eligible)throw denied();
    }

    public record BookingOperationScope(@NotNull @Positive Long organizationId,@Positive Long complexId,
        @Positive Long locationId,@NotBlank @Size(max=64) String operation){}

    @PostMapping("/booking-operation/check")
    public ResponseEntity<Map<String,Object>> checkBookingOperation(
        @RequestHeader(value="X-FixOps-Service",required=false) String service,
        @RequestHeader(value="X-FixOps-Service-Key",required=false) String credential,
        @Valid @RequestBody BookingOperationScope scope,JwtAuthenticationToken token){
        requireServiceKey(service,credential);
        if(!"workorder".equals(service)||scope==null||scope.organizationId()==null||scope.organizationId()<=0
            ||(scope.complexId()!=null&&scope.complexId()<=0)||(scope.locationId()!=null&&scope.locationId()<=0)
            ||scope.operation()==null||token==null)throw denied();
        String op=scope.operation();
        String permission=switch(op){
            case "BOOKING_READ","BOOKING_ADMIN_READ","BOOKING_STAFF_READ","BOOKING_REQUESTED_READ" -> "BOOKING_READ";
            case "BOOKING_WRITE" -> "BOOKING_WRITE";
            case "BOOKING_APPROVE" -> "BOOKING_APPROVE";
            default -> throw denied();
        };
        ServicePermissionPolicy.require(service,List.of(permission));
        long member;
        try{member=Long.parseLong(token.getName());}catch(NumberFormatException e){throw denied();}
        if(member<=0)throw denied();
        long org=scope.organizationId();Long complex=scope.complexId(),location=scope.locationId();
        boolean allowTech=!Set.of("BOOKING_ADMIN_READ","BOOKING_REQUESTED_READ").contains(op);
        boolean allowUser=!Set.of("BOOKING_ADMIN_READ","BOOKING_STAFF_READ").contains(op);
        Object type=token.getToken().getClaims().getOrDefault("account_type","PERSONAL");
        var result=new LinkedHashMap<String,Object>();
        if("HOUSEHOLD".equals(type)){
            if(!allowUser||complex==null||location==null)throw denied();
            // Same live session, occupancy and resource policy as existing WorkOrder authorization.
            var existing=householdDecision(service,member,new Scope(org,complex,location),token);
            if(!(existing.get("data") instanceof Map<?,?> data))throw denied();
            if(Set.of("BOOKING_WRITE","BOOKING_APPROVE").contains(op)
                && !java.util.Objects.equals(location,data.get("homeLocationId")))throw denied();
            data.forEach((k,v)->result.put((String)k,v));
        }else{
            if(!"PERSONAL".equals(type)||token.getToken().hasClaim("occupancy_version"))throw denied();
            result.put("allowed",true);result.put("memberId",member);result.put("organizationId",org);
            result.put("complexId",complex);result.put("locationId",location);result.put("accountType","PERSONAL");
            List<Map<String,Object>> nonAdmins=List.of();
            if(allowTech||allowUser){
                nonAdmins=db.queryForList("""
                    select om.id,o.kind,om.role from organization_members om
                    join organizations o on o.id=om.organization_id and o.status='ACTIVE'
                    join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified and not m.platform_admin
                    where om.organization_id=? and om.member_id=? and om.status='ACTIVE'
                      and ((? and om.role='TECHNICIAN') or (? and om.role='USER'))
                      and ((o.kind='FACTORY' and cast(? as bigint) is null) or
                        (o.kind='BUILDING' and om.role='TECHNICIAN' and exists(select 1 from member_complex_access a
                          join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=o.id and cm.status='ACTIVE'
                          join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                          where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN')))
                    """,org,member,allowTech,allowUser,complex,complex);
            }
            if(nonAdmins.size()>1)throw denied();
            if(nonAdmins.size()==1){
                var row=nonAdmins.getFirst();
                result.put("membershipId",row.get("id"));result.put("organizationKind",row.get("kind"));result.put("role",row.get("role"));
            }else{
                var d=AdminPermissionPolicy.requireBatch(db,org,member,complex,List.of(permission));
                result.put("membershipId",d.membershipId());result.put("organizationKind",d.organizationKind());
                result.put("role","ADMIN");result.put("adminKind",d.adminKind());
            }
        }
        result.put("operation",op);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }

    // 관련 회원 이름 조회 요청
    public record MemberNamesScope(

            @NotNull @Positive Long organizationId,

            @Positive Long complexId,

            @Positive Long locationId,

            @NotBlank @Pattern(regexp = "REPORT_OWNER|REPORT_STAFF|BOOKING|WORKORDER|INVENTORY|STATISTICS|STATISTICS_AUDIT") String context,

            @NotNull @Size(min = 1, max = 50) List<@NotNull @Positive Long> memberIds

    ) {
    }


    // 관련 회원 이름 조회 응답
    public record MemberNameData(

            Long memberId,

            String displayName

    ) {
    }


    // WorkOrder 관련 회원 표시 이름 조회
    @PostMapping("/member-names")
    public ResponseEntity<Map<String, Object>> getMemberNames(

            @RequestHeader(value = "X-FixOps-Service", required = false) String service,

            @RequestHeader(value = "X-FixOps-Service-Key", required = false) String credential,

            @Valid @RequestBody MemberNamesScope scope,

            JwtAuthenticationToken token) {

        // 1. WorkOrder 서비스, 또는 Inventory 서비스(INVENTORY 용도로만) 호출 허용
        //    Inventory: 기술자 사용 내역의 처리자 이름 (기술자는 조직 회원 목록 API 권한이 없다, 2026-12-15)
        if (token == null || scope == null || scope.context() == null) throw denied();
        boolean inventoryCaller = "inventory".equals(service) && "INVENTORY".equals(scope.context());
        boolean workorderCaller = "workorder".equals(service) && Set.of(
            "REPORT_OWNER", "REPORT_STAFF", "BOOKING", "WORKORDER", "STATISTICS", "STATISTICS_AUDIT"
        ).contains(scope.context());
        if (!workorderCaller && !inventoryCaller) {

            throw denied();
        }


        // 2. 내부 서비스 인증키 검증
        requireServiceKey(service, credential);


        // 3. 기존 인증·인가 정책 재사용
        switch (scope.context()) {

            // 본인 신고 상세 및 방문 예약
            case "REPORT_OWNER" -> {

                var result = check(service, credential,
                                   new Scope(scope.organizationId(), scope.complexId(), scope.locationId()), token);

                if (!(result.get("data") instanceof Map<?, ?> data) || !"USER".equals(data.get("role"))) {

                    throw denied();
                }
            }


            // 관리자 및 기술자 신고 상세
            case "REPORT_STAFF" -> checkReportOperation(
                    service, credential,
                    new ReportOperationScope(scope.organizationId(), scope.complexId(), "REPORT_READ"),
                    token);


            // 예약 상세
            case "BOOKING" -> checkBookingOperation(
                    service, credential,
                    new BookingOperationScope(scope.organizationId(), scope.complexId(), scope.locationId(),
                                              "BOOKING_READ"),
                    token);

            // Statistics contexts must retain the exact operation/owner gate.
            case "STATISTICS", "STATISTICS_AUDIT" -> {
                if (scope.locationId() != null) throw denied();
                checkWorkOrderOperation(service, credential,
                    new WorkOrderOperationScope(scope.organizationId(), scope.complexId(),
                        "STATISTICS".equals(scope.context()) ? "STATISTICS_READ" : "STATISTICS_AUDIT_READ"), token);
            }

            // 작업지시 상세
            case "WORKORDER" -> checkWorkOrderOperation(
                    service,
                    credential,
                    new WorkOrderOperationScope(scope.organizationId(), scope.complexId(), "WORKORDER_READ"),
                    token);

            // 재고 사용 기록 (Inventory 전용): 재고 조회 권한(STOCK_READ)이 있는 사람만. 기존 재고 권한 확인을 그대로 쓴다
            case "INVENTORY" -> checkInventoryOperation(
                    service,
                    credential,
                    new InventoryOperationScope(scope.organizationId(), scope.complexId(), "STOCK_READ"),
                    token);


            default -> throw denied();
        }


        // 4. 회원 이름 일괄 조회
        List<MemberNameData> names = findMemberNames(scope);


        // 5. 캐시 방지 및 응답 반환
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(names));
    }

    // 조직 및 단지 범위 내 관련 회원 이름 일괄 조회
    private List<MemberNameData> findMemberNames(MemberNamesScope scope) {

        // 1. 중복 회원 ID 제거
        List<Long> memberIds = scope.memberIds().stream().distinct().toList();


        // 2. SQL IN 절 파라미터 생성
        String placeholders = String.join(",", Collections.nCopies(memberIds.size(), "?"));


        // 3. SQL 파라미터 구성
        List<Object> params = new ArrayList<>();

        params.add(scope.organizationId());
        params.addAll(memberIds);

        params.add(scope.complexId());
        params.add(scope.complexId());
        params.add(scope.complexId());
        params.add(scope.complexId());


        // Statistics names are limited to active personal administrators in the same scope.
        String statisticsFilter = ("STATISTICS".equals(scope.context()) || "STATISTICS_AUDIT".equals(scope.context()))
            ? "AND m.account_type = 'PERSONAL' AND om.role = 'ADMIN'" : "";
        // 4. 회원 이름 조회
        String sql = """
                SELECT DISTINCT
                    m.id AS member_id,
                    m.display_name
                FROM members m
                JOIN organization_members om
                    ON om.member_id = m.id
                JOIN organizations o
                    ON o.id = om.organization_id
                WHERE om.organization_id = ?
                  AND m.id IN (%s)
                  AND om.status = 'ACTIVE'
                  AND o.status = 'ACTIVE'
                  AND m.platform_admin = false
                  %s
                  AND (
                      (
                          o.kind = 'FACTORY'
                          AND CAST(? AS BIGINT) IS NULL
                          AND m.account_type = 'PERSONAL'
                      )
                      OR
                      (
                          o.kind = 'BUILDING'
                          AND CAST(? AS BIGINT) IS NOT NULL
                          AND (
                              (
                                  m.account_type = 'PERSONAL'
                                  AND om.role IN ('ADMIN', 'TECHNICIAN')
                                  AND EXISTS (
                                      SELECT 1
                                      FROM member_complex_access a
                                      WHERE a.organization_member_id = om.id
                                        AND a.complex_id = ?
                                        AND a.status = 'ACTIVE'
                                        AND a.access_scope = om.role
                                  )
                              )
                              OR
                              (
                                  m.account_type = 'HOUSEHOLD'
                                  AND om.role = 'USER'
                                  AND EXISTS (
                                      SELECT 1
                                      FROM household_accounts h
                                      WHERE h.member_id = m.id
                                        AND h.organization_id = om.organization_id
                                        AND h.complex_id = ?
                                        AND h.occupancy_status = 'ACTIVE'
                                  )
                              )
                          )
                      )
                  )
                ORDER BY m.id
                """.formatted(placeholders, statisticsFilter);


        // 5. 조회 결과 변환
        return db.query(sql, (rs, rowNum) -> new MemberNameData(

                rs.getLong("member_id"),

                rs.getString("display_name")

        ), params.toArray());
    }
}
