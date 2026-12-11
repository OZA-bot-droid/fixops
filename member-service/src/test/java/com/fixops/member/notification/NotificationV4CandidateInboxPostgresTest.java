package com.fixops.member.notification;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import static org.junit.jupiter.api.Assertions.*;

/** Uses the existing disposable PostgreSQL fixture. No production gate change. */
class NotificationV4CandidateInboxPostgresTest extends NotificationV4RecipientPolicyPostgresTest {
    private NotificationV4CandidateInbox inbox(){
        return new NotificationV4CandidateInbox(db,(ApplicationEventPublisher) event -> {});
    }
    private long insert(Owner owner, String type,Long complex,Long location){
        String source=type.equals("ASSET_REGISTERED")?"ASSET":"INVENTORY";
        String resource=type.equals("ASSET_REGISTERED")?"ASSET":"PART_REQUEST";
        return db.queryForObject("""
            INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,
                complex_id,location_id,event_type,resource_id,schema_version,source_service,resource_type)
            VALUES (?,?,'ADMIN',?,?,?,1,4,?,?) RETURNING id
            """,Long.class,UUID.randomUUID(),owner.membership(),complex,location,type,source,resource);
    }
    @Test void buildingScopeIncludesOnlySelectedAssetAndOrganizationInventory(){
        Owner o=owner("BUILDING");long c=complex(o),other=complex(o);
        var scope=new NotificationV4CandidateInbox.Scope(o.member(),o.membership(),o.org(),c);
        // PostgreSQL transactional DDL: test only, rollback restores the constraint and all inserted rows.
        tx.executeWithoutResult(status->{
            try{
                db.execute("ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed");
                long asset=insert(o,"ASSET_REGISTERED",c,5L);
                insert(o,"ASSET_REGISTERED",other,6L);
                long stock=insert(o,"INVENTORY_REQUESTED",null,null);
                var inbox=inbox();
                assertEquals(List.of(stock,asset),inbox.candidates(scope,null,20,false).stream().map(NotificationV4CandidateInbox.Row::id).toList());
                assertEquals(2L,inbox.candidateUnreadCount(scope));
                assertEquals(List.of(asset),inbox.assetCandidates(scope,null,20,false).stream().map(NotificationV4CandidateInbox.Row::id).toList());
                var orgOnly=new NotificationV4CandidateInbox.Scope(o.member(),o.membership(),o.org(),null);
                assertEquals(List.of(stock),inbox.candidates(orgOnly,null,20,false).stream().map(NotificationV4CandidateInbox.Row::id).toList());
                assertTrue(inbox.candidates(new NotificationV4CandidateInbox.Scope(o.member(),o.membership(),o.org(),999999L),null,20,false).isEmpty());
                assertTrue(inbox.candidates(new NotificationV4CandidateInbox.Scope(o.member()+100000L,o.membership(),o.org(),c),null,20,false).isEmpty());
                assertEquals(0L,db.queryForObject("SELECT count(*) FROM visible_member_notifications WHERE id IN (?,?)",Long.class,asset,stock));
                var row=inbox.findAsset(scope,asset);
                assertEquals(1,inbox.markVerifiedAssets(scope,List.of(row),true));
                assertEquals(0,inbox.markVerifiedAssets(scope,List.of(row),true));
                assertEquals(1L,inbox.candidateUnreadCount(scope));
                db.update("UPDATE member_complex_access SET status='REVOKED' WHERE organization_member_id=? AND complex_id=?",o.membership(),c);
                assertTrue(inbox.candidates(scope,null,20,false).isEmpty());
                assertThrows(org.springframework.web.server.ResponseStatusException.class,()->inbox.markVerifiedAssets(scope,List.of(row),true));
            }finally{status.setRollbackOnly();}
        });
    }
}
