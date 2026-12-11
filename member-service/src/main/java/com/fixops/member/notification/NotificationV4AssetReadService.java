package com.fixops.member.notification;

import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * Staged ASSET_REGISTERED read pipeline, deliberately not wired into any public
 * controller or NotificationService. Source endpoint verifies resource scope,
 * not the viewer's full domain ACL. Do not activate before domain ACL review,
 * batched source verification and public API/session contract tests.
 */
@Service
class NotificationV4AssetReadService {
    private static final int MAX_SCAN = 100;
    private final NotificationV4CandidateInbox inbox;
    private final NotificationSourceVerificationClient source;

    NotificationV4AssetReadService(NotificationV4CandidateInbox inbox, NotificationSourceVerificationClient source) {
        this.inbox=inbox; this.source=source;
    }

    record Page(List<NotificationV4CandidateInbox.Row> items, Long nextCursor) {}

    Page list(NotificationV4CandidateInbox.Scope scope, Long before, int size, boolean unreadOnly) {
        if(size<1 || size>50 || (before!=null && before<=0))throw new IllegalArgumentException("INVALID_NOTIFICATION_PAGE");
        var rows=scan(scope,before,unreadOnly,size+1);
        boolean more=rows.size()>size;
        var items=List.copyOf(rows.subList(0,Math.min(size,rows.size())));
        return new Page(items,more?items.getLast().id():null);
    }

    long unreadCount(NotificationV4CandidateInbox.Scope scope) {
        return scan(scope,null,true,MAX_SCAN+1).size();
    }

    void markRead(NotificationV4CandidateInbox.Scope scope,long id) {
        requireOutsideTransaction();
        var candidate=inbox.findAsset(scope,id);
        var verified=verify(scope,candidate,false);
        if(verified==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        inbox.markVerifiedAssets(scope,List.of(verified),true);
    }

    int markAllRead(NotificationV4CandidateInbox.Scope scope) {
        var verified=scan(scope,null,true,MAX_SCAN+1);
        return inbox.markVerifiedAssets(scope,verified,false);
    }

    private List<NotificationV4CandidateInbox.Row> scan(NotificationV4CandidateInbox.Scope scope,Long before,
            boolean unreadOnly,int needed) {
        requireOutsideTransaction();
        var verified=new ArrayList<NotificationV4CandidateInbox.Row>();
        int scanned=0;
        Long cursor=before;
        // A hard deadline and scan cap prevent an unbounded series of HTTP calls.
        // If exhausted, never return a misleading partial count or mark-all result.
        long deadline=System.nanoTime()+java.time.Duration.ofSeconds(5).toNanos();
        while(scanned<MAX_SCAN) {
            int take=Math.min(20,MAX_SCAN-scanned);
            var candidates=inbox.assetCandidates(scope,cursor,take,unreadOnly);
            for(var row:candidates) {
                if(System.nanoTime()-deadline>=0)throw unavailable();
                var current=verify(scope,row,unreadOnly);
                if(current!=null)verified.add(current);
                scanned++;
                cursor=row.id();
                if(verified.size()>=needed)return List.copyOf(verified);
            }
            if(candidates.size()<take)return List.copyOf(verified);
        }
        // Exactly MAX_SCAN rows may still be a complete scan. Probe one more
        // candidate without performing additional HTTP checks.
        if(!inbox.assetCandidates(scope,cursor,1,unreadOnly).isEmpty())throw unavailable();
        return List.copyOf(verified);
    }

    private NotificationV4CandidateInbox.Row verify(NotificationV4CandidateInbox.Scope scope,
            NotificationV4CandidateInbox.Row candidate,boolean unreadOnly) {
        if(candidate==null || candidate.locationId()==null || !"ASSET_REGISTERED".equals(candidate.eventType()))return null;
        // The existing source verifier consumes only the asset scope fields.
        // This projection is not a wire event or a receipt claim; createdAt is
        // the stored inbox timestamp, not an assertion about event occurrence.
        var projection = new NotificationEventV4Decoder.Event(candidate.eventId(),
            NotificationEventV4Decoder.Type.ASSET_REGISTERED,candidate.createdAt(),
            scope.organizationId(),candidate.complexId(),candidate.locationId(),
            candidate.resourceId(),null,null,new NotificationEventV4Decoder.Empty());
        if(!source.verify(projection))return null;
        // Local authorization may have changed while the source call was in flight.
        var current=inbox.findAsset(scope,candidate.id());
        if(!candidate.sameIdentity(current) || (unreadOnly && current.readAt()!=null))return null;
        return current;
    }

    private static void requireOutsideTransaction() {
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("V4_SOURCE_VERIFICATION_REQUIRES_NO_TRANSACTION");
    }
    private static TransientDataAccessResourceException unavailable() {
        return new TransientDataAccessResourceException("V4 asset verification scan limit exceeded");
    }
}
