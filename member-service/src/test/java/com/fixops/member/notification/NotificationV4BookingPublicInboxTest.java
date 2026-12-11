package com.fixops.member.notification;
import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.NotificationService;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class NotificationV4BookingPublicInboxTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final NotificationService legacy=mock(NotificationService.class);
    final NotificationV4CandidateInbox candidates=mock(NotificationV4CandidateInbox.class);
    final NotificationV4AssetBatchClient asset=mock(NotificationV4AssetBatchClient.class);
    final NotificationV4BookingBatchClient booking=mock(NotificationV4BookingBatchClient.class);
    final AuthSessionCache sessions=mock(AuthSessionCache.class);
    final NotificationV4PublicInbox inbox=new NotificationV4PublicInbox(db,legacy,candidates,asset,sessions,mock(PlatformTransactionManager.class),false);
    final UUID sid=UUID.randomUUID();
    final JwtAuthenticationToken auth=new JwtAuthenticationToken(Jwt.withTokenValue("token").header("alg","RS256").subject("1")
        .issuedAt(Instant.now().minusSeconds(10)).expiresAt(Instant.now().plusSeconds(300)).claim("sid",sid.toString()).claim("account_type","PERSONAL").build());
    final NotificationV4CandidateInbox.Scope scope=new NotificationV4CandidateInbox.Scope(1L,2L,3L,4L);
    final NotificationV4CandidateInbox.Row row=new NotificationV4CandidateInbox.Row(10L,UUID.randomUUID(),"BOOKING_CONFIRMED",5L,4L,6L,Instant.EPOCH,null);
    final NotificationV4BookingBatchClient.Item item=new NotificationV4BookingBatchClient.Item(row.eventId(),row.resourceId(),row.eventType());
    void setup(){
        ReflectionTestUtils.setField(inbox,"bookingEnabled",true);
        ReflectionTestUtils.setField(inbox,"bookingSource",booking);
        when(sessions.isActive(sid,1L)).thenReturn(true);
        when(db.queryForList(anyString(),eq(Long.class),eq(1L),eq(3L))).thenReturn(List.of(2L));
        when(candidates.bookingCandidates(scope,null,100,true)).thenReturn(List.of(row));
        when(candidates.findBooking(scope,10L)).thenReturn(row);
    }
    @Test void countAndListRequireLiveSourceAcl(){
        setup();when(legacy.unread(1L,3L,4L)).thenReturn(2L);
        when(booking.verify("Bearer token",scope,List.of(item))).thenReturn(Set.of(item));
        assertTrue(inbox.enabled());assertEquals(3L,inbox.count(auth,1L,3L,4L));
        when(legacy.list(1L,3L,4L,null,1,true)).thenReturn(new NotificationService.Page(List.of(Map.of("id","9")),null));
        var page=inbox.list(auth,1L,3L,4L,null,1,true);
        assertEquals("10",page.items().getFirst().get("id"));assertEquals("10",page.nextCursor());
        when(booking.verify("Bearer token",scope,List.of(item))).thenReturn(Set.of());
        assertEquals(2L,inbox.count(auth,1L,3L,4L));
        verifyNoInteractions(asset);
    }
    @Test void singleReadCannotBypassSource(){
        setup();doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND)).when(legacy).markRead(1L,3L,4L,10L);
        when(booking.verify("Bearer token",scope,List.of(item))).thenReturn(Set.of());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->inbox.read(auth,1L,3L,4L,10L)).getStatusCode().value());
        verify(candidates,never()).markVerifiedBookings(any(),anyList(),anyBoolean());
        when(booking.verify("Bearer token",scope,List.of(item))).thenReturn(Set.of(item));
        inbox.read(auth,1L,3L,4L,10L);
        verify(candidates).markVerifiedBookings(scope,List.of(row),true);
    }
}
