package com.fixops.member.service;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** PostgreSQL is the durable work queue. Each unit and its result commit together. */
@Component
public class HouseholdBatchWorker {
    private static final Logger log=LoggerFactory.getLogger(HouseholdBatchWorker.class);
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final HouseholdBatchService jobs;
    private final AssetUnitClient asset;
    private final TransactionTemplate tx;
    private final java.util.concurrent.atomic.AtomicBoolean draining=new java.util.concurrent.atomic.AtomicBoolean();
    public HouseholdBatchWorker(JdbcTemplate db,HouseholdAccountService accounts,HouseholdBatchService jobs,AssetUnitClient asset,PlatformTransactionManager manager){
        this.db=db;this.accounts=accounts;this.jobs=jobs;this.asset=asset;this.tx=new TransactionTemplate(manager);
    }
    record Job(UUID id,long org,long complex,long actor){}
    record Item(long location,String building,String unit,int attempt){}
    @Configuration(proxyBeanMethods=false)
    @EnableScheduling
    static class Scheduling {}
    @Scheduled(fixedDelayString="${fixops.household.batch.poll-ms:1500}")
    public void drain(){
        if(!draining.compareAndSet(false,true))return;
        try{
            var candidates=db.query("""
                select j.id,j.organization_id,j.complex_id,j.requested_by from household_account_batch_jobs j
                where j.status in ('PENDING','RUNNING') and exists(select 1 from household_account_batch_items i where i.job_id=j.id and i.status='PENDING' and i.next_attempt_at<=now())
                order by j.created_at,j.id limit 1
                """,(rs,n)->new Job(rs.getObject(1,UUID.class),rs.getLong(2),rs.getLong(3),rs.getLong(4)));
            if(candidates.isEmpty())return;
            process(candidates.getFirst());
        }catch(RuntimeException ex){log.warn("Household batch drain failed: {}",ex.getClass().getSimpleName());}
        finally{draining.set(false);}
    }
    private void process(Job job){
        // Fetch one validated Asset snapshot per slice, not one remote call per unit.
        Map<Long,AssetUnitClient.DirectUnit> units=new HashMap<>();boolean available=true;
        try{for(var unit:asset.directUnits(job.org(),job.complex()))units.put(unit.locationId(),unit);}
        catch(RuntimeException ex){available=false;}
        final boolean ready=available;
        var items=db.query("""
            select location_id,building_no,unit_no,attempt_count from household_account_batch_items
            where job_id=? and status='PENDING' and next_attempt_at<=now() order by location_id limit 10
            """,(rs,n)->new Item(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getInt(4)),job.id());
        for(Item item:items){
            try{tx.executeWithoutResult(status->{
                if(!lockAndAuthorize(job))return;
                if(!stillPending(job,item))return;
                db.update("update household_account_batch_jobs set status='RUNNING' where id=?",job.id());
                if(!ready){recordFailure(job,item,"DEPENDENCY_UNAVAILABLE",true);return;}
                var current=units.get(item.location());
                if(current==null||!Objects.equals(current.buildingNo(),item.building())||!Objects.equals(current.unitNo(),item.unit())){
                    recordFailure(job,item,"LOCATION_CHANGED",false);return;
                }
                String disposition=accounts.createBatchUnit(job.org(),job.complex(),current);
                db.update("update household_account_batch_items set status=?,attempt_count=attempt_count+1,error_code=null where job_id=? and location_id=?",disposition,job.id(),item.location());
                jobs.finish(job.id());
            });}
            catch(RuntimeException ex){
                // The failed transaction has rolled back all three account INSERTs.
                String code="PROCESSING_FAILURE";boolean retry=false;
                if(ex instanceof ResponseStatusException r&&r.getStatusCode().value()==409)code="LOCATION_SCOPE_CONFLICT";
                else if(ex instanceof org.springframework.dao.TransientDataAccessException||ex instanceof org.springframework.dao.RecoverableDataAccessException||ex instanceof org.springframework.dao.DataAccessResourceFailureException||ex instanceof org.springframework.transaction.TransactionException){code="TRANSIENT_FAILURE";retry=true;}
                final String reason=code;final boolean canRetry=retry;
                try{tx.executeWithoutResult(status->{if(lockAndAuthorize(job)&&stillPending(job,item))recordFailure(job,item,reason,canRetry);});}
                catch(RuntimeException failure){log.warn("Household batch failure recording deferred: {}",failure.getClass().getSimpleName());}
            }
        }
    }
    private boolean lockAndAuthorize(Job job){
        // Same ordering as existing mutations; the org lock also serializes multiple replicas.
        db.queryForList("select id from organizations where id=? for update",job.org());
        db.queryForList("select id from apartment_complexes where id=? for update",job.complex());
        var rows=db.queryForList("select status from household_account_batch_jobs where id=? for update",job.id());
        if(rows.isEmpty()||!HouseholdBatchService.active(rows.getFirst()))return false;
        try{AdminPermissionPolicy.require(db,job.org(),job.actor(),job.complex(),"HOUSEHOLD_GENERATE");}
        catch(ResponseStatusException ex){
            if(ex.getStatusCode().value()!=403)throw ex;
            db.update("update household_account_batch_items set status='FAILED',error_code='ORG_ACCESS_DENIED' where job_id=? and status='PENDING'",job.id());
            jobs.finish(job.id());return false;
        }
        return true;
    }
    private boolean stillPending(Job job,Item item){
        return Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from household_account_batch_items where job_id=? and location_id=? and status='PENDING' and attempt_count=? and next_attempt_at<=now())",Boolean.class,job.id(),item.location(),item.attempt()));
    }
    private void recordFailure(Job job,Item item,String code,boolean retry){
        boolean again=retry&&item.attempt()<2;
        int delay=switch(item.attempt()){case 0->10;case 1->30;default->60;};
        db.update("update household_account_batch_items set status=?,error_code=?,attempt_count=attempt_count+1,next_attempt_at=now()+(? * interval '1 second') where job_id=? and location_id=?",again?"PENDING":"FAILED",code,delay,job.id(),item.location());
        jobs.finish(job.id());
    }
}
