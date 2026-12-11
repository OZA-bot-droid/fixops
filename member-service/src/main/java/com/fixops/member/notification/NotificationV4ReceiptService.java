package com.fixops.member.notification;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** A receipt is committed in the same transaction as the inbox rows. */
@Service
class NotificationV4ReceiptService {
    enum Claim { NEW, DUPLICATE }
    private final JdbcTemplate db;
    NotificationV4ReceiptService(JdbcTemplate db){this.db=db;}

    /** Read-only preflight: never reserves an event or treats a collision as a duplicate. */
    boolean alreadyProcessed(NotificationEventV4Decoder.Event event){
        if(TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Receipt preflight requires no transaction");
        return verifyExisting(event,fingerprint(event),false);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public Claim claim(NotificationEventV4Decoder.Event event){
        if(!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Notification receipt requires a transaction");
        byte[] digest=fingerprint(event);
        int inserted=db.update("""
            INSERT INTO notification_event_receipts(event_id,schema_version,source_service,payload_sha256)
            VALUES (?,4,?,?) ON CONFLICT(event_id) DO NOTHING
            """,event.eventId(),event.type().source,digest);
        if(inserted==1)return Claim.NEW;
        verifyExisting(event,digest,true);
        return Claim.DUPLICATE;
    }
    private boolean verifyExisting(NotificationEventV4Decoder.Event event,byte[] digest,boolean required){
        var rows=db.query("""
            SELECT schema_version,source_service,payload_sha256
            FROM notification_event_receipts WHERE event_id=?
            """,(rs,i)->new Stored(rs.getObject("schema_version",Integer.class),rs.getString("source_service"),rs.getBytes("payload_sha256")),event.eventId());
        if(rows.isEmpty()&&!required)return false;
        if(rows.size()!=1)throw new org.springframework.dao.TransientDataAccessResourceException("Receipt winner not visible");
        var existing=rows.getFirst();
        if(!Objects.equals(existing.version(),4)||!event.type().source.equals(existing.source())
            ||existing.digest()==null||!MessageDigest.isEqual(digest,existing.digest()))
            throw new IllegalArgumentException("NOTIFICATION_EVENT_ID_COLLISION");
        return true;
    }
    private record Stored(Integer version,String source,byte[] digest){}

    // Keep the original versioned semantic fingerprint byte-for-byte compatible.
    static byte[] fingerprint(NotificationEventV4Decoder.Event e){
        try{
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(bytes)){
                field(out,"fixops-notification-v4-fingerprint-1");
                field(out,e.eventId());field(out,e.type().source);field(out,e.type().name());
                field(out,e.type().resource);field(out,e.occurredAt());field(out,e.organizationId());
                field(out,e.complexId());field(out,e.locationId());field(out,e.resourceId());
                field(out,e.operationId());field(out,e.actorMemberId());
                switch(e.subject()){
                    case NotificationEventV4Decoder.Empty ignored -> field(out,"EMPTY");
                    case NotificationEventV4Decoder.Join s -> {field(out,"JOIN");field(out,s.applicantMemberId());field(out,s.decision());}
                    case NotificationEventV4Decoder.Requester s -> {field(out,"REQUESTER");field(out,s.requesterMemberId());}
                    case NotificationEventV4Decoder.Decision s -> {field(out,"DECISION");field(out,s.requesterMemberId());field(out,s.decision());}
                    case NotificationEventV4Decoder.Booking s -> {field(out,"BOOKING");field(out,s.workOrderId());field(out,s.requesterMemberId());field(out,s.occupancyVersion());field(out,s.homeLocationId());}
                }
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        }catch(IOException|NoSuchAlgorithmException failure){throw new IllegalStateException("Notification fingerprint failure",failure);}
    }
    private static void field(DataOutputStream out,Object value)throws IOException{
        if(value==null){out.writeInt(-1);return;}
        byte[] bytes=value.toString().getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);out.write(bytes);
    }
}
