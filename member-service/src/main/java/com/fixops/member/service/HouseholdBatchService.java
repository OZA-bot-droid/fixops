package com.fixops.member.service;

import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdBatchService {
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final AssetUnitClient asset;
    private final ApplicationEventPublisher events;
    public record Queued(UUID jobId) {}
    public HouseholdBatchService(JdbcTemplate db,HouseholdAccountService accounts,AssetUnitClient asset,ApplicationEventPublisher events){
        this.db=db;this.accounts=accounts;this.asset=asset;this.events=events;
    }
    static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
    static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    static boolean active(Map<String,Object> row){return Set.of("PENDING","RUNNING").contains(row.get("status"));}
    private List<AssetUnitClient.DirectUnit> units(long org,long complex){
        var units=asset.directUnits(org,complex);
        if(units.isEmpty())throw conflict();
        return units;
    }
    private Map<Long,Boolean> existing(long org,long complex,List<AssetUnitClient.DirectUnit> units){
        var result=new HashMap<Long,Boolean>();
        // IDs come from validated Asset response; bind every value, do not interpolate IDs.
        for(int start=0;start<units.size();start+=500){
            var group=units.subList(start,Math.min(start+500,units.size()));
            var marks=String.join(",",Collections.nCopies(group.size(),"?"));
            for(var row:db.queryForList("select location_id,organization_id,complex_id from household_accounts where location_id in ("+marks+")",group.stream().map(AssetUnitClient.DirectUnit::locationId).toArray()))
                result.put(number(row,"location_id"),number(row,"organization_id")==org&&number(row,"complex_id")==complex);
        }
        return result;
    }
    @Transactional
    public Map<String,Object> preview(long actor,long org,long complex){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");
        var units=units(org,complex);var existing=existing(org,complex,units);
        long skipped=existing.values().stream().filter(Boolean.TRUE::equals).count();
        return Map.of("totalCount",units.size(),"newCount",units.size()-existing.size(),"skippedCount",skipped,"reviewCount",existing.size()-skipped);
    }
    @Transactional
    public Map<String,Object> submit(long actor,long org,long complex,UUID key){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");
        if(key==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        var previous=db.queryForList("select id from household_account_batch_jobs where organization_id=? and complex_id=? and requested_by=? and request_key=?",org,complex,actor,key);
        if(!previous.isEmpty())return view((UUID)previous.getFirst().get("id"));
        var running=db.queryForList("select id from household_account_batch_jobs where organization_id=? and complex_id=? and status in ('PENDING','RUNNING')",org,complex);
        if(!running.isEmpty())return view((UUID)running.getFirst().get("id"));
        var units=units(org,complex);var existing=existing(org,complex,units);UUID id=UUID.randomUUID();
        db.update("insert into household_account_batch_jobs(id,organization_id,complex_id,requested_by,request_key,status) values (?,?,?,?,?,'PENDING')",id,org,complex,actor,key);
        db.batchUpdate("insert into household_account_batch_items(job_id,location_id,building_no,unit_no,status,error_code) values (?,?,?,?,?,?)",units,100,(ps,u)->{
            Boolean found=existing.get(u.locationId());
            ps.setObject(1,id);ps.setLong(2,u.locationId());ps.setString(3,u.buildingNo());ps.setString(4,u.unitNo());
            ps.setString(5,found==null?"PENDING":found?"SKIPPED":"FAILED");ps.setString(6,Boolean.FALSE.equals(found)?"LOCATION_SCOPE_CONFLICT":null);
        });
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,'HOUSEHOLD_GENERATE','household',?,?)",actor,Long.toString(complex),org);
        finish(id);events.publishEvent(new Queued(id));return view(id);
    }
    @Transactional
    public Map<String,Object> latest(long actor,long org,long complex){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");
        var rows=db.queryForList("select id from household_account_batch_jobs where organization_id=? and complex_id=? order by created_at desc,id desc limit 20",org,complex);
        return Map.of("items",rows.stream().map(r->view((UUID)r.get("id"))).toList());
    }
    @Transactional
    public Map<String,Object> get(long actor,long org,long complex,UUID id){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");requireJob(org,complex,id);return view(id);
    }
    @Transactional
    public Map<String,Object> items(long actor,long org,long complex,UUID id,String state,int page,int size){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");requireJob(org,complex,id);
        if(!Set.of("ALL","PENDING","CREATED","SKIPPED","FAILED","CANCELLED").contains(state)||page<0||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        String filter=" from household_account_batch_items where job_id=? and (?='ALL' or status=?)";
        long total=db.queryForObject("select count(*)"+filter,Long.class,id,state,state);
        var items=db.queryForList("select cast(location_id as text) as location_id,building_no,unit_no,status,error_code,attempt_count"+filter+" order by building_no,unit_no,location_id limit ? offset ?",id,state,state,size,(long)page*size);
        return Map.of("items",items,"total",total);
    }
    @Transactional
    public Map<String,Object> cancel(long actor,long org,long complex,UUID id){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");var job=requireJob(org,complex,id);
        if(number(job,"requested_by")!=actor)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        if(active(job)){
            db.update("update household_account_batch_items set status='CANCELLED' where job_id=? and status='PENDING'",id);
            db.update("update household_account_batch_jobs set status='CANCELLED',completed_at=now() where id=?",id);
        }
        return view(id);
    }
    @Transactional
    public Map<String,Object> retry(long actor,long org,long complex,UUID id){
        accounts.scope(actor,org,complex,"HOUSEHOLD_GENERATE");var job=requireJob(org,complex,id);
        if(number(job,"requested_by")!=actor)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        if(active(job))return view(id);
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from household_account_batch_jobs where organization_id=? and complex_id=? and status in ('PENDING','RUNNING'))",Boolean.class,org,complex)))throw conflict();
        int changed=db.update("update household_account_batch_items set status='PENDING',attempt_count=0,error_code=null,next_attempt_at=now() where job_id=? and status='FAILED' and error_code in ('TRANSIENT_FAILURE','DEPENDENCY_UNAVAILABLE')",id);
        if(changed>0){db.update("update household_account_batch_jobs set status='PENDING',completed_at=null where id=?",id);events.publishEvent(new Queued(id));}
        return view(id);
    }
    Map<String,Object> requireJob(long org,long complex,UUID id){
        var rows=db.queryForList("select * from household_account_batch_jobs where id=? and organization_id=? and complex_id=?",id,org,complex);
        if(rows.size()!=1)throw missing();return rows.getFirst();
    }
    Map<String,Object> view(UUID id){
        return db.queryForMap("""
            select cast(j.id as text) as "jobId",j.status,j.created_at as "createdAt",j.completed_at as "completedAt",
            count(i.location_id) as "totalCount",count(*) filter(where i.status='CREATED') as "successCount",
            count(*) filter(where i.status='SKIPPED') as "skippedCount",count(*) filter(where i.status='FAILED') as "failedCount",
            count(*) filter(where i.status='PENDING') as "pendingCount",count(*) filter(where i.status='CANCELLED') as "cancelledCount",
            count(*) filter(where i.status in ('CREATED','SKIPPED','FAILED')) as "processedCount",
            count(*) filter(where i.status='FAILED' and i.error_code in ('TRANSIENT_FAILURE','DEPENDENCY_UNAVAILABLE')) as "retryableCount"
            from household_account_batch_jobs j left join household_account_batch_items i on i.job_id=j.id where j.id=? group by j.id
            """,id);
    }
    void finish(UUID id){
        var v=view(id);if(number(v,"pendingCount")>0)return;
        String state=number(v,"cancelledCount")>0?"CANCELLED":number(v,"failedCount")==0?"COMPLETED":number(v,"successCount")+number(v,"skippedCount")==0?"FAILED":"PARTIALLY_COMPLETED";
        db.update("update household_account_batch_jobs set status=?,completed_at=now() where id=? and status in ('PENDING','RUNNING')",state,id);
    }
}
