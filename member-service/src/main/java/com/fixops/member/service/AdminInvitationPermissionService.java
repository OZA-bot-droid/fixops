package com.fixops.member.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Preparation only: never inserts effective grants or organization membership. */
@Service
public class AdminInvitationPermissionService {
    private final JdbcTemplate db;
    public AdminInvitationPermissionService(JdbcTemplate db){this.db=db;}
    public record Selection(String complexId,List<String> permissionCodes,List<String> bundleCodes) {}
    public record Change(String expectedScopeVersion,List<Selection> selections) {}
    public record Definition(String buildingScope,boolean factoryAllowed) {}
    record Grant(Long complexId,String code) {}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private String lockOwner(long org,long actor){
        if(org<=0||actor<=0)throw invalid();
        var rows=db.queryForList("select kind from organizations where id=? and status='ACTIVE' for update",org);
        if(rows.size()!=1)throw denied();
        OrganizationAdminPolicy.requireOwner(db,org,actor);
        return (String)rows.getFirst().get("kind");
    }
    private Map<String,Object> lockInvitation(long org,long actor,long invitation){
        if(invitation<=0)throw invalid();
        var rows=db.queryForList("""
            select scope_version,created_by from invitations where id=? and organization_id=? and role='ADMIN'
              and revoked_at is null and activated_at is null and (accepted_at is not null or expires_at>now()) for update
            """,invitation,org);
        if(rows.size()!=1||((Number)rows.getFirst().get("created_by")).longValue()!=actor)throw conflict();
        return rows.getFirst();
    }
    @Transactional
    public Map<String,Object> catalog(long org,long actor){
        String kind=lockOwner(org,actor);
        return Map.of("organizationKind",kind,
            "permissions",db.queryForList("select code,display_name,building_scope,factory_allowed from admin_permission_catalog order by code"),
            "bundles",db.queryForList("select code,display_name from admin_permission_bundles order by code"),
            "bundleItems",db.queryForList("select bundle_code,permission_code from admin_permission_bundle_items order by bundle_code,permission_code"));
    }
    private Map<String,Object> result(long invitation,long version){
        return Map.of("id",Long.toString(invitation),"scopeVersion",Long.toString(version),
            "complexIds",AdminInvitationScopePolicy.load(db,invitation).stream().map(String::valueOf).toList(),
            "permissions",db.queryForList("select complex_id::text as \"complexId\",permission_code as code from admin_invitation_permissions where invitation_id=? order by complex_id nulls first,permission_code",invitation));
    }
    @Transactional
    public Map<String,Object> read(long org,long actor,long invitation){
        lockOwner(org,actor);
        var row=lockInvitation(org,actor,invitation);
        return result(invitation,((Number)row.get("scope_version")).longValue());
    }
    @Transactional
    public Map<String,Object> replace(long org,long actor,long invitation,Change request){
        if(request==null)throw invalid();
        long expected=HouseholdOccupancyProfileService.decimal(request.expectedScopeVersion(),true);
        String kind=lockOwner(org,actor);
        var row=lockInvitation(org,actor,invitation);
        long current=((Number)row.get("scope_version")).longValue();
        if(current!=expected||current==Long.MAX_VALUE)throw conflict();
        var scope=AdminInvitationScopePolicy.normalize(kind,AdminInvitationScopePolicy.load(db,invitation));
        AdminInvitationScopePolicy.validate(db,org,actor,scope);
        Map<String,Definition> definitions=new HashMap<>();
        for(var p:db.queryForList("select code,building_scope,factory_allowed from admin_permission_catalog"))
            definitions.put((String)p.get("code"),new Definition((String)p.get("building_scope"),Boolean.TRUE.equals(p.get("factory_allowed"))));
        Map<String,Set<String>> bundles=new HashMap<>();
        for(var b:db.queryForList("select bundle_code,permission_code from admin_permission_bundle_items"))
            bundles.computeIfAbsent((String)b.get("bundle_code"),k->new HashSet<>()).add((String)b.get("permission_code"));
        var grants=expand(kind,scope,definitions,bundles,request.selections());
        db.update("delete from admin_invitation_permissions where invitation_id=?",invitation);
        for(var g:grants)if(db.update("insert into admin_invitation_permissions(invitation_id,complex_id,permission_code) values (?,?,?)",invitation,g.complexId(),g.code())!=1)throw conflict();
        if(db.update("update invitations set scope_version=scope_version+1 where id=? and scope_version=?",invitation,current)!=1)throw conflict();
        if(db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state) values (?,'ADMIN_INVITATION_PERMISSION_CHANGE','membership',?,?,?,?)",actor,Long.toString(invitation),org,Long.toString(current),Long.toString(current+1))!=1)throw conflict();
        return result(invitation,current+1);
    }
    // Explicit allowlist: sensitive personal profile reads and AI actions require opt-in.
    private static final Set<String> DEFAULT_READ_CODES=Set.of(
        "ROSTER_READ","HOUSEHOLD_READ","LOCATION_READ","ASSET_READ","REPORT_READ",
        "WORKORDER_READ","PART_READ","STOCK_READ","PART_REQUEST_READ","BOOKING_READ",
        "AI_DOCUMENT_READ","STATISTICS_READ","MEMBER_READ");
    static List<Grant> defaultReadGrants(String kind,List<Long> scope,Map<String,Definition> definitions){
        var selections=new ArrayList<Selection>();
        var orgCodes=definitions.entrySet().stream()
            .filter(e->DEFAULT_READ_CODES.contains(e.getKey()))
            .filter(e->"FACTORY".equals(kind)?e.getValue().factoryAllowed():"ORG".equals(e.getValue().buildingScope()))
            .map(Map.Entry::getKey).sorted().toList();
        selections.add(new Selection(null,orgCodes,List.of()));
        if("BUILDING".equals(kind)){
            var complexCodes=definitions.entrySet().stream()
                .filter(e->DEFAULT_READ_CODES.contains(e.getKey())&&"COMPLEX".equals(e.getValue().buildingScope()))
                .map(Map.Entry::getKey).sorted().toList();
            for(long id:scope)selections.add(new Selection(Long.toString(id),complexCodes,List.of()));
        }
        return expand(kind,scope,definitions,Map.of(),selections);
    }
    static void seedReadDefaults(JdbcTemplate db,long invitation,String kind,List<Long> scope){
        Map<String,Definition> definitions=new HashMap<>();
        for(var p:db.queryForList("select code,building_scope,factory_allowed from admin_permission_catalog"))
            definitions.put((String)p.get("code"),new Definition((String)p.get("building_scope"),Boolean.TRUE.equals(p.get("factory_allowed"))));
        for(var g:defaultReadGrants(kind,scope,definitions))
            if(db.update("insert into admin_invitation_permissions(invitation_id,complex_id,permission_code) values (?,?,?)",invitation,g.complexId(),g.code())!=1)throw conflict();
    }
    static List<Grant> expand(String kind,List<Long> scope,Map<String,Definition> definitions,Map<String,Set<String>> bundles,List<Selection> selections){
        if(selections==null||selections.size()>101||!("BUILDING".equals(kind)||"FACTORY".equals(kind)))throw invalid();
        Set<Long> seen=new HashSet<>();
        List<Grant> grants=new ArrayList<>();
        for(var s:selections){
            if(s==null)throw invalid();
            Long id=s.complexId()==null?null:HouseholdOccupancyProfileService.decimal(s.complexId(),false);
            if(!seen.add(id))throw invalid();
            if(id!=null&&(!"BUILDING".equals(kind)||!scope.contains(id)))throw denied();
            var codes=new TreeSet<>(checked(s.permissionCodes(),64));
            for(String bundle:checked(s.bundleCodes(),32)){
                var items=bundles.get(bundle);if(items==null||items.isEmpty())throw invalid();codes.addAll(items);
            }
            for(String code:codes){
                var p=definitions.get(code);if(p==null)throw invalid();
                if("FACTORY".equals(kind)?!p.factoryAllowed():(id==null?!"ORG".equals(p.buildingScope()):!"COMPLEX".equals(p.buildingScope())))throw invalid();
                grants.add(new Grant(id,code));
            }
        }
        if(grants.size()>4000)throw invalid();
        return List.copyOf(grants);
    }
    private static Set<String> checked(List<String> values,int max){
        if(values==null||values.size()>max)throw invalid();
        Set<String> result=new HashSet<>();
        for(String v:values)if(v==null||!v.matches("[A-Z][A-Z0-9_]{0,63}")||!result.add(v))throw invalid();
        return result;
    }
}
