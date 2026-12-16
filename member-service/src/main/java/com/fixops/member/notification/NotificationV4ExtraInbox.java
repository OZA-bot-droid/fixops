package com.fixops.member.notification;

import com.fixops.member.service.HouseholdAuthorizationService;
import com.fixops.member.service.NotificationService;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

@Service
public class NotificationV4ExtraInbox {
    private static final int MAX=100;
    private static final String FILTER="""
      member_id=? AND membership_id=? AND organization_id=? AND complex_id IS NOT DISTINCT FROM CAST(? AS bigint)
      AND occupancy_version IS NOT DISTINCT FROM CAST(? AS bigint) AND recipient_home_location_id IS NOT DISTINCT FROM CAST(? AS bigint) AND event_type=?
      """;
    private static final String SELECT="SELECT id,event_id,event_type,resource_id,operation_id,created_at,read_at FROM candidate_notification_v4_extra_visibility WHERE "+FILTER;
    private final JdbcTemplate db;
    private final NotificationService legacy;
    private final HouseholdAuthorizationService households;
    private final NotificationV4BookingBatchClient bookings;
    private final NotificationV4AiBatchClient ai;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher signals;
    private final boolean householdEnabled,aiEnabled;
    public NotificationV4ExtraInbox(JdbcTemplate db,NotificationService legacy,HouseholdAuthorizationService households,
      NotificationV4BookingBatchClient bookings,NotificationV4AiBatchClient ai,PlatformTransactionManager manager,ApplicationEventPublisher signals,
      @Value("${FIXOPS_V4_HOUSEHOLD_BOOKING_ENABLED:false}") boolean householdEnabled,@Value("${FIXOPS_V4_AI_ENABLED:false}") boolean aiEnabled){
        this.db=db;this.legacy=legacy;this.households=households;this.bookings=bookings;this.ai=ai;this.tx=new TransactionTemplate(manager);this.signals=signals;
        this.householdEnabled=householdEnabled;this.aiEnabled=aiEnabled;
    }
    public boolean householdEnabled(){return householdEnabled;}
    boolean aiEnabled(){return aiEnabled;}
    record Scope(long member,long membership,long org,Long complex,Long occupancy,Long home,String type){}
    record Row(long id,UUID eventId,String eventType,long resourceId,UUID operationId,Instant created,Instant read,String resourceName){
        Row(long id,UUID eventId,String eventType,long resourceId,UUID operationId,Instant created,Instant read){this(id,eventId,eventType,resourceId,operationId,created,read,null);}
        Row withResourceName(String name){return new Row(id,eventId,eventType,resourceId,operationId,created,read,name);}
        boolean same(Row x){return x!=null&&id==x.id&&eventId.equals(x.eventId)&&eventType.equals(x.eventType)&&resourceId==x.resourceId&&Objects.equals(operationId,x.operationId);}
    }
    private static Scope scope(HouseholdAuthorizationService.Scope h){return new Scope(h.memberId(),h.membershipId(),h.organizationId(),h.complexId(),h.occupancyVersion(),h.locationId(),"BOOKING_CONFIRMED");}
    Scope aiScope(long member,long org,Long complex){
        if(!aiEnabled)return null;
        var ids=db.queryForList("SELECT id FROM organization_members WHERE member_id=? AND organization_id=? AND status='ACTIVE' AND role='ADMIN'",Long.class,member,org);
        return ids.size()==1?new Scope(member,ids.getFirst(),org,complex,null,null,"AI_DOCUMENT_INDEXED"):null;
    }
    private static Object[] args(Scope s,Object... tail){
        Object[] a=new Object[7+tail.length];a[0]=s.member;a[1]=s.membership;a[2]=s.org;a[3]=s.complex;a[4]=s.occupancy;a[5]=s.home;a[6]=s.type;
        System.arraycopy(tail,0,a,7,tail.length);return a;
    }
    private List<Row> query(Scope s,String tail,Object... values){
        if(s==null)return List.of();
        return db.query(SELECT+tail,(r,i)->new Row(r.getLong(1),r.getObject(2,UUID.class),r.getString(3),r.getLong(4),r.getObject(5,UUID.class),r.getTimestamp(6).toInstant(),r.getTimestamp(7)==null?null:r.getTimestamp(7).toInstant()),args(s,values));
    }
    private Row find(Scope s,long id){var a=query(s," AND id=?",id);return a.size()==1?a.getFirst():null;}
    private static NotificationV4BookingBatchClient.Item bookingItem(Row r){return new NotificationV4BookingBatchClient.Item(r.eventId,r.resourceId,r.eventType);}
    private static NotificationV4AiBatchClient.Item aiItem(Row r){return new NotificationV4AiBatchClient.Item(r.resourceId,r.operationId);}
    private List<Row> verified(JwtAuthenticationToken auth,Scope s,List<Row> rows,boolean unread){
        if(s==null||rows.isEmpty())return List.of();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        Set<?> allowed=s.occupancy!=null?bookings.verify("Bearer "+auth.getToken().getTokenValue(),new NotificationV4CandidateInbox.Scope(s.member,s.membership,s.org,s.complex),rows.stream().map(NotificationV4ExtraInbox::bookingItem).distinct().toList()):
            ai.verify(s.member,s.org,s.complex,rows.stream().map(NotificationV4ExtraInbox::aiItem).distinct().toList());
        var result=new ArrayList<Row>();
        for(var r:rows){
            Object item=s.occupancy!=null?bookingItem(r):aiItem(r);
            if(!allowed.contains(item))continue;
            var current=find(s,r.id);
            if(r.same(current)&&(!unread||current.read==null))result.add(current.withResourceName(NotificationVerifiedItems.nameFor(allowed,item)));
        }
        return List.copyOf(result);
    }
    List<Row> scan(JwtAuthenticationToken auth,Scope s,Long before,boolean unread,int needed){
        if(s==null)return List.of();
        var tail=(unread?" AND read_at IS NULL":"")+" AND (CAST(? AS bigint) IS NULL OR id<CAST(? AS bigint)) ORDER BY id DESC LIMIT ?";
        var rows=query(s,tail,before,before,MAX);var valid=verified(auth,s,rows,unread);
        if(rows.size()==MAX&&valid.size()<needed&&!query(s,tail,rows.getLast().id,rows.getLast().id,1).isEmpty())throw NotificationV4AiBatchClient.unavailable();
        return valid;
    }
    List<Row> checkOne(JwtAuthenticationToken auth,Scope s,long id){var row=find(s,id);return row==null?List.of():verified(auth,s,List.of(row),false);}
    static Map<String,Object> item(Row r){var map=new LinkedHashMap<String,Object>();map.put("id",Long.toString(r.id));map.put("event_type",r.eventType);map.put("resource_id",Long.toString(r.resourceId));map.put("created_at",r.created);map.put("read_at",r.read);if(r.resourceName!=null)map.put("resource_name",r.resourceName);return map;}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
    int mark(Scope s,List<Row> rows,boolean single){
        if(rows.isEmpty()){if(single)throw missing();return 0;}
        return Objects.requireNonNull(tx.execute(status->{
            db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",s.org);
            if(s.complex!=null)db.queryForList("SELECT id FROM apartment_complexes WHERE id=? FOR UPDATE",s.complex);
            if(s.occupancy!=null)db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE",s.member);
            int changed=0;
            for(var r:rows){
                if(!r.same(find(s,r.id))){if(single)throw missing();continue;}
                int n=db.update("UPDATE member_notifications SET read_at=GREATEST(now(),created_at) WHERE id=? AND read_at IS NULL AND id IN (SELECT id FROM candidate_notification_v4_extra_visibility WHERE "+FILTER+")",append(r.id,args(s)));
                changed+=n;
            }
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(s.member,s.occupancy));return changed;
        }));
    }
    private static Object[] append(long id,Object[] rest){var a=new Object[rest.length+1];a[0]=id;System.arraycopy(rest,0,a,1,rest.length);return a;}
    private void session(HouseholdAuthorizationService.Scope h,UUID sid){if(!h.equals(households.requireSession(h.memberId(),sid,h.occupancyVersion())))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    public NotificationService.Page householdList(JwtAuthenticationToken auth,HouseholdAuthorizationService.Scope h,UUID sid,Long before,int size,boolean unread){
        session(h,sid);var old=legacy.listHousehold(h,before,size,unread);var all=new ArrayList<Map<String,Object>>(old.items());
        scan(auth,scope(h),before,unread,size+1).forEach(r->all.add(item(r)));all.sort(Comparator.comparingLong((Map<String,Object> r)->Long.parseLong((String)r.get("id"))).reversed());
        boolean more=old.nextCursor()!=null||all.size()>size;var result=List.copyOf(all.subList(0,Math.min(size,all.size())));session(h,sid);
        return new NotificationService.Page(result,more&&!result.isEmpty()?(String)result.getLast().get("id"):null);
    }
    public long householdCount(JwtAuthenticationToken auth,HouseholdAuthorizationService.Scope h,UUID sid){session(h,sid);long n=legacy.unreadHousehold(h)+scan(auth,scope(h),null,true,MAX+1).size();session(h,sid);return n;}
    public void householdRead(JwtAuthenticationToken auth,HouseholdAuthorizationService.Scope h,UUID sid,long id){
        session(h,sid);try{legacy.markReadHousehold(h,sid,id);return;}catch(ResponseStatusException e){if(e.getStatusCode().value()!=404)throw e;}
        var s=scope(h);var checked=checkOne(auth,s,id);tx.executeWithoutResult(status->{db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",h.organizationId());db.queryForList("SELECT id FROM apartment_complexes WHERE id=? FOR UPDATE",h.complexId());db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE",h.memberId());session(h,sid);mark(s,checked,true);});
    }
    public int householdReadAll(JwtAuthenticationToken auth,HouseholdAuthorizationService.Scope h,UUID sid){
        session(h,sid);var s=scope(h);var checked=scan(auth,s,null,true,MAX+1);
        return Objects.requireNonNull(tx.execute(status->{db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",h.organizationId());db.queryForList("SELECT id FROM apartment_complexes WHERE id=? FOR UPDATE",h.complexId());db.queryForList("SELECT id FROM members WHERE id=? FOR UPDATE",h.memberId());session(h,sid);return legacy.markAllReadHousehold(h,sid)+mark(s,checked,false);}));
    }
}
