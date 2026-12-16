package com.fixops.member.notification;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.NotificationService;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * Source-verified personal V4 inbox. Each domain is separately enabled.
 * Household and legacy paths stay intact.
 */
@Service
public class NotificationV4PublicInbox {
    private static final int MAX_SCAN=100;
    private final JdbcTemplate db;
    private final NotificationService legacy;
    private final NotificationV4CandidateInbox candidates;
    private final NotificationV4AssetBatchClient source;
    private final AuthSessionCache sessions;
    private final TransactionTemplate tx;
    private final boolean enabled;
    public NotificationV4PublicInbox(JdbcTemplate db,NotificationService legacy,NotificationV4CandidateInbox candidates,
        NotificationV4AssetBatchClient source,AuthSessionCache sessions,PlatformTransactionManager manager,
        @Value("${FIXOPS_V4_ASSET_READ_ENABLED:false}") boolean enabled) {
        this.db=db;this.legacy=legacy;this.candidates=candidates;this.source=source;this.sessions=sessions;
        this.tx=new TransactionTemplate(manager);this.enabled=enabled;
    }
    @org.springframework.beans.factory.annotation.Autowired
    private NotificationV4InventoryBatchClient inventorySource;
    @Value("${FIXOPS_V4_INVENTORY_ENABLED:false}")
    private boolean inventoryEnabled;
    @org.springframework.beans.factory.annotation.Autowired
    private NotificationV4BookingBatchClient bookingSource;
    @Value("${FIXOPS_V4_BOOKING_ENABLED:false}")
    private boolean bookingEnabled;
    @org.springframework.beans.factory.annotation.Autowired
    private NotificationV4ExtraInbox extra;
    public boolean enabled(){return enabled||inventoryEnabled||bookingEnabled||(extra!=null&&extra.aiEnabled());}
    private NotificationV4CandidateInbox.Scope bookingScope(long member,long org,Long complex){
        if(!bookingEnabled)return null;
        var ids=db.queryForList("""
            SELECT om.id FROM organization_members om
            JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
            JOIN members m ON m.id=om.member_id AND m.account_type='PERSONAL' AND m.email_verified AND NOT m.platform_admin
            WHERE om.member_id=? AND om.organization_id=? AND om.status='ACTIVE'
              AND (om.role IN ('ADMIN','TECHNICIAN') OR (om.role='USER' AND o.kind='FACTORY'))
            """,Long.class,member,org);
        return ids.size()==1?new NotificationV4CandidateInbox.Scope(member,ids.getFirst(),org,complex):null;
    }
    private static NotificationV4BookingBatchClient.Item bookingItem(NotificationV4CandidateInbox.Row r){
        return new NotificationV4BookingBatchClient.Item(r.eventId(),r.resourceId(),r.eventType());
    }
    private List<NotificationV4CandidateInbox.Row> verifiedBooking(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,List<NotificationV4CandidateInbox.Row> rows,boolean unreadOnly){
        if(!bookingEnabled||scope==null||rows.isEmpty())return List.of();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        var allowed=bookingSource.verify("Bearer "+auth.getToken().getTokenValue(),scope,rows.stream().map(NotificationV4PublicInbox::bookingItem).distinct().toList());
        var result=new ArrayList<NotificationV4CandidateInbox.Row>();
        for(var row:rows){
            if(!allowed.contains(bookingItem(row)))continue;
            var current=candidates.findBooking(scope,row.id());
            if(row.sameIdentity(current)&&(!unreadOnly||current.readAt()==null))result.add(current.withResourceName(NotificationVerifiedItems.nameFor(allowed,bookingItem(row))));
        }
        return List.copyOf(result);
    }
    private List<NotificationV4CandidateInbox.Row> scanBooking(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,Long before,boolean unreadOnly,int needed){
        if(!bookingEnabled||scope==null)return List.of();
        var rows=candidates.bookingCandidates(scope,before,MAX_SCAN,unreadOnly);
        var valid=verifiedBooking(auth,scope,rows,unreadOnly);
        if(rows.size()==MAX_SCAN&&valid.size()<needed&&!candidates.bookingCandidates(scope,rows.getLast().id(),1,unreadOnly).isEmpty())throw NotificationV4BookingBatchClient.unavailable();
        return valid;
    }
    private static NotificationV4InventoryBatchClient.Item inventoryItem(NotificationV4CandidateInbox.Row r){
        return new NotificationV4InventoryBatchClient.Item(r.eventId(),r.resourceId(),r.eventType());
    }
    private List<NotificationV4CandidateInbox.Row> verifiedInventory(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,List<NotificationV4CandidateInbox.Row> rows,boolean unreadOnly){
        if(!inventoryEnabled||scope==null||rows.isEmpty())return List.of();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        var allowed=inventorySource.verify("Bearer "+auth.getToken().getTokenValue(),scope,rows.stream().map(NotificationV4PublicInbox::inventoryItem).distinct().toList());
        var result=new ArrayList<NotificationV4CandidateInbox.Row>();
        for(var row:rows){
            if(!allowed.contains(inventoryItem(row)))continue;
            var current=candidates.findInventory(scope,row.id());
            if(row.sameIdentity(current)&&(!unreadOnly||current.readAt()==null))result.add(current.withResourceName(NotificationVerifiedItems.nameFor(allowed,inventoryItem(row))));
        }
        return List.copyOf(result);
    }
    private List<NotificationV4CandidateInbox.Row> scanInventory(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,Long before,boolean unreadOnly,int needed){
        if(!inventoryEnabled||scope==null)return List.of();
        var rows=candidates.inventoryCandidates(scope,before,MAX_SCAN,unreadOnly);
        var valid=verifiedInventory(auth,scope,rows,unreadOnly);
        if(rows.size()==MAX_SCAN&&valid.size()<needed&&!candidates.inventoryCandidates(scope,rows.getLast().id(),1,unreadOnly).isEmpty())throw NotificationV4InventoryBatchClient.unavailable();
        return valid;
    }
    private void session(JwtAuthenticationToken auth,long member) {
        var token=auth.getToken();
        try {
            if(!"PERSONAL".equals(token.getClaims().getOrDefault("account_type","PERSONAL"))||
                token.hasClaim("occupancy_version")||!Long.toString(member).equals(token.getSubject())||
                token.getExpiresAt()==null||!token.getExpiresAt().isAfter(Instant.now())||
                !sessions.isActive(UUID.fromString(token.getClaimAsString("sid")),member))throw unauthorized();
        } catch(IllegalArgumentException|NullPointerException ex){throw unauthorized();}
    }
    private static ResponseStatusException unauthorized(){return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"SESSION_NOT_ACTIVE");}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");}
    private NotificationV4CandidateInbox.Scope scope(long member,long org,Long complex) {
        var ids=db.queryForList("""
            SELECT om.id FROM organization_members om
            JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
            JOIN members m ON m.id=om.member_id AND m.account_type='PERSONAL' AND m.email_verified AND NOT m.platform_admin
            WHERE om.member_id=? AND om.organization_id=? AND om.status='ACTIVE' AND om.role IN ('ADMIN','TECHNICIAN')
            """,Long.class,member,org);
        return ids.size()==1?new NotificationV4CandidateInbox.Scope(member,ids.getFirst(),org,complex):null;
    }
    private static NotificationV4AssetBatchClient.Item item(NotificationV4CandidateInbox.Row row){
        return new NotificationV4AssetBatchClient.Item(row.resourceId(),row.locationId());
    }
    private List<NotificationV4CandidateInbox.Row> verified(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,
        List<NotificationV4CandidateInbox.Row> rows,boolean unreadOnly) {
        if(scope==null||rows.isEmpty())return List.of();
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
        var requested=rows.stream().map(NotificationV4PublicInbox::item).distinct().toList();
        var allowed=source.verify("Bearer "+auth.getToken().getTokenValue(),scope,requested);
        var result=new ArrayList<NotificationV4CandidateInbox.Row>();
        for(var row:rows) {
            if(!allowed.contains(item(row)))continue;
            var current=candidates.findAsset(scope,row.id());
            if(row.sameIdentity(current)&&(!unreadOnly||current.readAt()==null))result.add(current.withResourceName(NotificationVerifiedItems.nameFor(allowed,item(row))));
        }
        return List.copyOf(result);
    }
    private List<NotificationV4CandidateInbox.Row> scan(JwtAuthenticationToken auth,NotificationV4CandidateInbox.Scope scope,
        Long before,boolean unreadOnly,int needed) {
        if(!enabled||scope==null)return List.of();
        var rows=candidates.assetCandidates(scope,before,MAX_SCAN,unreadOnly);
        var valid=verified(auth,scope,rows,unreadOnly);
        // Fail closed rather than return a partial exact count or read-all result.
        if(rows.size()==MAX_SCAN&&valid.size()<needed&&!candidates.assetCandidates(scope,rows.getLast().id(),1,unreadOnly).isEmpty())
            throw NotificationV4AssetBatchClient.unavailable();
        return valid;
    }
    private static Map<String,Object> itemMap(NotificationV4CandidateInbox.Row row){
        Map<String,Object> item=new LinkedHashMap<>();
        item.put("id",Long.toString(row.id()));item.put("event_type",row.eventType());
        item.put("resource_id",Long.toString(row.resourceId()));item.put("created_at",row.createdAt());item.put("read_at",row.readAt());
        if(row.resourceName()!=null)item.put("resource_name",row.resourceName());
        return item;
    }
    public NotificationService.Page list(JwtAuthenticationToken auth,long member,long org,Long complex,Long before,int size,boolean unreadOnly) {
        session(auth,member);
        var old=legacy.list(member,org,complex,before,size,unreadOnly);
        var rows=scan(auth,scope(member,org,complex),before,unreadOnly,size+1);
        var inventory=scanInventory(auth,scope(member,org,complex),before,unreadOnly,size+1);
        var booking=scanBooking(auth,bookingScope(member,org,complex),before,unreadOnly,size+1);
        var all=new ArrayList<Map<String,Object>>(old.items());rows.forEach(r->all.add(itemMap(r)));inventory.forEach(r->all.add(itemMap(r)));booking.forEach(r->all.add(itemMap(r)));
        if(extra!=null)extra.scan(auth,extra.aiScope(member,org,complex),before,unreadOnly,size+1).forEach(r->all.add(NotificationV4ExtraInbox.item(r)));
        all.sort(Comparator.comparingLong((Map<String,Object> r)->Long.parseLong((String)r.get("id"))).reversed());
        boolean more=all.size()>size||old.nextCursor()!=null;
        var result=List.copyOf(all.subList(0,Math.min(size,all.size())));
        session(auth,member);
        return new NotificationService.Page(result,more&&!result.isEmpty()?(String)result.getLast().get("id"):null);
    }
    public long count(JwtAuthenticationToken auth,long member,long org,Long complex) {
        session(auth,member);
        long count=legacy.unread(member,org,complex)+scan(auth,scope(member,org,complex),null,true,MAX_SCAN+1).size();
        count+=scanInventory(auth,scope(member,org,complex),null,true,MAX_SCAN+1).size();
        count+=scanBooking(auth,bookingScope(member,org,complex),null,true,MAX_SCAN+1).size();
        if(extra!=null)count+=extra.scan(auth,extra.aiScope(member,org,complex),null,true,MAX_SCAN+1).size();
        session(auth,member);return count;
    }
    public void read(JwtAuthenticationToken auth,long member,long org,Long complex,long id) {
        session(auth,member);
        // The legacy visibility view cannot contain V4 rows. Only a legacy 404 falls through.
        try{legacy.markRead(member,org,complex,id);return;}
        catch(ResponseStatusException ex){if(ex.getStatusCode().value()!=404)throw ex;}
        var s=scope(member,org,complex);
        var row=s==null||!enabled?null:candidates.findAsset(s,id);
        if(row==null){
            var inventory=s==null||!inventoryEnabled?null:candidates.findInventory(s,id);
            if(inventory!=null){
                var checked=verifiedInventory(auth,s,List.of(inventory),false);
                if(checked.isEmpty())throw missing();
                session(auth,member);candidates.markVerifiedInventory(s,checked,true);return;
            }
            var bs=bookingScope(member,org,complex);
            var booking=bs==null?null:candidates.findBooking(bs,id);
            if(booking==null){
                if(extra==null)throw missing();var as=extra.aiScope(member,org,complex);var aiRows=extra.checkOne(auth,as,id);
                if(aiRows.isEmpty())throw missing();session(auth,member);extra.mark(as,aiRows,true);return;
            }
            var checked=verifiedBooking(auth,bs,List.of(booking),false);
            if(checked.isEmpty())throw missing();
            session(auth,member);candidates.markVerifiedBookings(bs,checked,true);return;
        }
        var rows=verified(auth,s,List.of(row),false);
        if(rows.isEmpty())throw missing();
        session(auth,member);
        candidates.markVerifiedAssets(s,rows,true);
    }
    public int readAll(JwtAuthenticationToken auth,long member,long org,Long complex) {
        session(auth,member);
        var s=scope(member,org,complex);
        var rows=scan(auth,s,null,true,MAX_SCAN+1);
        var inventory=scanInventory(auth,s,null,true,MAX_SCAN+1);
        var bs=bookingScope(member,org,complex);
        var booking=scanBooking(auth,bs,null,true,MAX_SCAN+1);
        var as=extra==null?null:extra.aiScope(member,org,complex);
        var aiRows=extra==null?java.util.List.<NotificationV4ExtraInbox.Row>of():extra.scan(auth,as,null,true,MAX_SCAN+1);
        session(auth,member);
        // Source calls have ended. One local transaction for all verified sets of rows.
        return Objects.requireNonNull(tx.execute(status->{
            session(auth,member);
            if(!rows.isEmpty()||!inventory.isEmpty()||!booking.isEmpty()||!aiRows.isEmpty()) {
                db.queryForList("SELECT id FROM organizations WHERE id=? FOR UPDATE",org);
                if(complex!=null)db.queryForList("SELECT id FROM apartment_complexes WHERE id=? FOR UPDATE",complex);
            }
            int changed=legacy.markAllRead(member,org,complex);
            return changed+(rows.isEmpty()?0:candidates.markVerifiedAssets(s,rows,false))+(inventory.isEmpty()?0:candidates.markVerifiedInventory(s,inventory,false))+(booking.isEmpty()?0:candidates.markVerifiedBookings(bs,booking,false))+(aiRows.isEmpty()?0:extra.mark(as,aiRows,false));
        }));
    }
}
