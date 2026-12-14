package com.fixops.member.notification;
import com.fixops.member.service.AuthSessionCache;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.UUID;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NotificationV4JoinInboxGateTest {
    @Test void disabledAdmissionDoesNotClaimOrWrite(){
        var db=mock(JdbcTemplate.class);var receipts=mock(NotificationV4ReceiptService.class);
        var signals=mock(ApplicationEventPublisher.class);var sessions=mock(AuthSessionCache.class);
        var inbox=new NotificationV4JoinInbox(db,receipts,signals,sessions,false);
        var e=new NotificationEventV4Decoder.Event(UUID.randomUUID(),NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED,Instant.EPOCH,1,null,null,2,null,3L,new NotificationEventV4Decoder.Join(4,"REJECTED"));
        assertThrows(IllegalArgumentException.class,()->inbox.receive(e));
        verifyNoInteractions(db,receipts,signals,sessions);
    }
}
