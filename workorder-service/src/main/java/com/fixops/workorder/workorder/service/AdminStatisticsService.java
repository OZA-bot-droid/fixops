package com.fixops.workorder.workorder.service;

import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;
import com.fixops.workorder.common.security.client.ScopedMemberNames;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.time.Instant;

@Service
public class AdminStatisticsService {
    private final JdbcTemplate db;
    private final MemberAuthorizationService authorization;
    private final StatisticsAuditService audit;
    private final MemberAuthorizationClient memberNames;
    public AdminStatisticsService(JdbcTemplate db,MemberAuthorizationService authorization,StatisticsAuditService audit,MemberAuthorizationClient memberNames){this.db=db;this.authorization=authorization;this.audit=audit;this.memberNames=memberNames;}
    private static Long nameId(String id){
        if(id==null)return null;
        try { long n=Long.parseLong(id);return n>0?n:null; }
        catch(NumberFormatException ex){return null;}
    }
    private ScopedMemberNames resolveNames(String bearer,ScopedMemberNames.Scope scope,MemberNameContext context,List<String> ids){
        var names=new ScopedMemberNames();
        for(String id:ids){Long value=nameId(id);if(value!=null)names.add(scope,value);}
        names.resolve(memberNames,bearer,context);
        return names;
    }
    public record Activity(String actorId,long created,long assignments,long statusChanges,String actorName){
        public Activity(String actorId,long created,long assignments,long statusChanges){this(actorId,created,assignments,statusChanges,null);}
    }
    public record Result(String organizationId,String complexId,int days,Instant checkedAt,List<Activity> items,boolean truncated){}
    static final String AGGREGATE_SQL="""
            with scoped as (
              select id,reported_by,created_at from work_order
              where organization_id=? and complex_id is not distinct from cast(? as bigint)
            ), events as (
              select h.changed_by as actor,1 as created,0 as assignments,0 as changes from work_order_history h join scoped s on s.id=h.work_order_id
              where h.from_status is null and h.actor_role='ADMIN' and h.created_at>=? and h.created_at<?
              union all
              select h.changed_by,0,1,0 from work_order_assignment_history h join scoped s on s.id=h.work_order_id
              where h.actor_role='ADMIN' and h.created_at>=? and h.created_at<?
              union all
              select h.changed_by,0,0,1 from work_order_history h join scoped s on s.id=h.work_order_id
              where h.from_status is not null and h.actor_role='ADMIN' and h.created_at>=? and h.created_at<?
            )
            select actor,sum(created) as created,sum(assignments) as assignments,sum(changes) as changes
            from events group by actor order by actor limit 101
            """;
    private static final org.slf4j.Logger AUDIT=org.slf4j.LoggerFactory.getLogger("fixops.audit.statistics");
    @Transactional(readOnly=true)
    public Result read(String bearer,Long org,Long complex,int days){
        Long actor=null;
        Long membership=null;
        try {
        if(org==null||org<=0||(complex!=null&&complex<=0)||!List.of(7,30,90).contains(days))throw new BusinessException(ErrorCode.INVALID_INPUT);
        var initial=authorize(bearer,org,complex);
        actor=initial.memberId();membership=initial.membershipId();
        Instant checked=Instant.now();
        var rows=db.query(AGGREGATE_SQL,
(r,n)->new Activity(Long.toString(r.getLong("actor")),r.getLong("created"),r.getLong("assignments"),r.getLong("changes")),
            org,complex,java.sql.Timestamp.from(checked.minusSeconds(days*86400L)),java.sql.Timestamp.from(checked),
            java.sql.Timestamp.from(checked.minusSeconds(days*86400L)),java.sql.Timestamp.from(checked),
            java.sql.Timestamp.from(checked.minusSeconds(days*86400L)),java.sql.Timestamp.from(checked));
        var scope=new ScopedMemberNames.Scope(org,complex,null);
        var visible=rows.subList(0,Math.min(100,rows.size()));
        var names=resolveNames(bearer,scope,MemberNameContext.STATISTICS,visible.stream().map(Activity::actorId).toList());
        var enriched=visible.stream().map(x->new Activity(x.actorId(),x.created(),x.assignments(),x.statusChanges(),names.get(scope,nameId(x.actorId())))).toList();
        var confirmed=authorize(bearer,org,complex);
        if(!java.util.Objects.equals(actor,confirmed.memberId())||!java.util.Objects.equals(membership,confirmed.membershipId()))throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        audit.record(actor,membership,org,complex,days,true,null);
        AUDIT.info("STATISTICS_READ outcome=SUCCESS actor={} org={} complex={} days={}",actor,org,complex,days);
        return new Result(org.toString(),complex==null?null:complex.toString(),days,checked,enriched,rows.size()>100);
        } catch(RuntimeException ex){
            try { audit.record(actor,membership,org,complex,days,false,ex.getClass().getSimpleName()); }
            catch(RuntimeException auditFailure){ AUDIT.error("STATISTICS_READ durable audit unavailable"); ex.addSuppressed(auditFailure); }
            AUDIT.warn("STATISTICS_READ outcome=FAILED actor={} org={} complex={} days={} errorType={}",actor,org,complex,days,ex.getClass().getSimpleName());
            throw ex;
        }
    }
    private com.fixops.workorder.common.security.dto.AuthorizationDecision authorize(String bearer,Long org,Long complex){
        return authorizeOperation(bearer,org,complex,"STATISTICS_READ");
    }
    private com.fixops.workorder.common.security.dto.AuthorizationDecision authorizeOperation(String bearer,Long org,Long complex,String operation){
        var decision=authorization.requireWorkOrderOperation(bearer,org,complex,operation);
        if(decision==null||!Boolean.TRUE.equals(decision.allowed())||decision.role()!=MemberRole.ADMIN
            ||decision.memberId()==null||decision.memberId()<=0||decision.membershipId()==null||decision.membershipId()<=0
            ||!"PERSONAL".equals(decision.accountType())||decision.occupancyVersion()!=null||decision.homeLocationId()!=null||decision.locationId()!=null
            ||!java.util.Objects.equals(org,decision.organizationId())||!java.util.Objects.equals(complex,decision.complexId()))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }
    public record AuditItem(String id,String actorId,String membershipId,int requestedDays,String outcome,String failureType,Instant occurredAt,String actorName){
        public AuditItem(String id,String actorId,String membershipId,int requestedDays,String outcome,String failureType,Instant occurredAt){this(id,actorId,membershipId,requestedDays,outcome,failureType,occurredAt,null);}
    }
    public record AuditPage(String organizationId,String complexId,List<AuditItem> items,String nextBeforeId){}
    @Transactional(readOnly=true)
    public AuditPage readAudit(String bearer,Long org,Long complex,Long beforeId,int limit){
        if(org==null||org<=0||(complex!=null&&complex<=0)||(beforeId!=null&&beforeId<=0)||limit<1||limit>100)
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        var initial=authorizeOperation(bearer,org,complex,"STATISTICS_AUDIT_READ");
        var rows=db.query("""
            select id,actor_id,membership_id,requested_days,outcome,failure_type,occurred_at
            from work_order_statistics_audit
            where organization_id=? and complex_id is not distinct from cast(? as bigint)
            and (cast(? as bigint) is null or id<cast(? as bigint))
            order by id desc limit ?
            """,(r,n)->new AuditItem(Long.toString(r.getLong("id")),r.getString("actor_id"),r.getString("membership_id"),r.getInt("requested_days"),r.getString("outcome"),r.getString("failure_type"),r.getTimestamp("occurred_at").toInstant()),org,complex,beforeId,beforeId,limit+1);
        var scope=new ScopedMemberNames.Scope(org,complex,null);
        var visible=rows.subList(0,Math.min(limit,rows.size()));
        var names=resolveNames(bearer,scope,MemberNameContext.STATISTICS_AUDIT,visible.stream().map(AuditItem::actorId).toList());
        var items=visible.stream().map(x->new AuditItem(x.id(),x.actorId(),x.membershipId(),x.requestedDays(),x.outcome(),x.failureType(),x.occurredAt(),names.get(scope,nameId(x.actorId())))).toList();
        var confirmed=authorizeOperation(bearer,org,complex,"STATISTICS_AUDIT_READ");
        if(!java.util.Objects.equals(initial.memberId(),confirmed.memberId())||!java.util.Objects.equals(initial.membershipId(),confirmed.membershipId()))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        AUDIT.info("STATISTICS_AUDIT_READ outcome=SUCCESS actor={} org={} complex={}",initial.memberId(),org,complex);
        return new AuditPage(org.toString(),complex==null?null:complex.toString(),items,rows.size()>limit?items.getLast().id():null);
    }
}
