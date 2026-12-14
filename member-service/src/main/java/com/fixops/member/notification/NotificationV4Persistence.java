package com.fixops.member.notification;

import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class NotificationV4Persistence {
    private final JdbcTemplate db;
    private final NotificationV4ReceiptService receipts;
    private final NotificationV4RecipientPolicy staff;
    private final NotificationV4PersonalRecipientPolicy personal;
    private final ApplicationEventPublisher signals;
    @org.springframework.beans.factory.annotation.Value("${FIXOPS_V4_HOUSEHOLD_BOOKING_ENABLED:false}")
    private boolean householdEnabled;
    @org.springframework.beans.factory.annotation.Value("${FIXOPS_V4_AI_ENABLED:false}")
    private boolean aiEnabled;

    NotificationV4Persistence(JdbcTemplate db,NotificationV4ReceiptService receipts,
        NotificationV4RecipientPolicy staff,NotificationV4PersonalRecipientPolicy personal,
        ApplicationEventPublisher signals){
        this.db=db;this.receipts=receipts;this.staff=staff;this.personal=personal;this.signals=signals;
    }

    // Not registered with the dispatcher yet. V34 admission remains closed.
    // Source verification must have completed outside this transaction.
    @Transactional
    public void persistVerified(NotificationEventV4Decoder.Event e){
        if(!supported(e))throw new IllegalArgumentException("V4_EVENT_NOT_ADMITTED");
        boolean household=e.subject() instanceof NotificationEventV4Decoder.Booking b&&b.occupancyVersion()!=null;
        if(household&&!householdEnabled)throw new IllegalArgumentException("V4_HOUSEHOLD_NOT_ADMITTED");
        if(e.type()==NotificationEventV4Decoder.Type.AI_DOCUMENT_INDEXED&&!aiEnabled)throw new IllegalArgumentException("V4_AI_NOT_ADMITTED");
        // Serialize with organization permission mutations and complex lifecycle.
        db.queryForList("select id from organizations where id=? for update",e.organizationId());
        if(e.complexId()!=null)
            db.queryForList("select id from apartment_complexes where id=? for update",e.complexId());
        if(household&&e.subject() instanceof NotificationEventV4Decoder.Booking b)
            db.queryForList("select id from members where id=? for update",b.requesterMemberId());
        if(receipts.claim(e)==NotificationV4ReceiptService.Claim.DUPLICATE)return;
        var recipients=switch(e.type()){
            case ASSET_REGISTERED,INVENTORY_REQUESTED -> staff.staffCandidates(e).stream()
                .map(r->new NotificationV4PersonalRecipientPolicy.Recipient(r.membershipId(),r.memberId(),r.role(),null,null)).toList();
            case INVENTORY_REQUEST_DECIDED,BOOKING_CONFIRMED,AI_DOCUMENT_INDEXED -> personal.candidates(e);
            default -> throw new IllegalArgumentException("V4_EVENT_NOT_ADMITTED");
        };
        for(var r:recipients){
            if(!household&&(r.occupancyVersion()!=null||r.homeLocationId()!=null))
                throw new IllegalArgumentException("V4_HOUSEHOLD_NOT_ADMITTED");
            int changed=db.update("""
                insert into member_notifications(event_id,recipient_membership_id,recipient_role,
                    complex_id,location_id,event_type,resource_id,schema_version,source_service,resource_type,operation_id,occupancy_version,recipient_home_location_id)
                values (?,?,?,?,?,?,?,4,?,?,?,?,?) on conflict(event_id,recipient_membership_id) do nothing
                """,e.eventId(),r.membershipId(),r.role(),e.complexId(),e.locationId(),e.type().name(),e.resourceId(),
                e.type().source,e.type().resource,e.operationId(),r.occupancyVersion(),r.homeLocationId());
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(r.memberId(),r.occupancyVersion()));
        }
    }

    static boolean supported(NotificationEventV4Decoder.Event e){
        return e.type()!=NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED
            && NotificationSourceVerificationClient.request(e)!=null;
    }
}
