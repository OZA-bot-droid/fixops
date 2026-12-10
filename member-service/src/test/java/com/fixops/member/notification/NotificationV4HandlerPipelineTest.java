package com.fixops.member.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationV4HandlerPipelineTest {
    final NotificationSourceVerificationClient source=mock(NotificationSourceVerificationClient.class);
    final NotificationV4Persistence persistence=mock(NotificationV4Persistence.class);
    final NotificationV4HandlerPipeline pipeline=new NotificationV4HandlerPipeline(source,persistence);
    final NotificationV4HandlerCatalog catalog=new NotificationV4HandlerCatalog(pipeline);
    NotificationEventV4Decoder.Event event(){
        return new NotificationEventV4Decoder.Event(UUID.randomUUID(),NotificationEventV4Decoder.Type.ASSET_REGISTERED,
            Instant.EPOCH,2L,3L,4L,5L,null,6L,new NotificationEventV4Decoder.Empty());
    }
    @Test void catalogStagesFiveButAdmitsNone(){
        assertEquals(5,catalog.stagedHandlers().size());
        assertEquals(5,catalog.stagedHandlers().stream().map(NotificationEventHandler::type).distinct().count());
        assertFalse(catalog.stagedHandlers().stream().anyMatch(h->h.type()==NotificationEventV4Decoder.Type.MEMBER_JOIN_DECIDED));
        assertTrue(catalog.admittedHandlers().isEmpty());
        assertEquals(NotificationEventDispatcher.Result.UNSUPPORTED,new NotificationEventDispatcher(catalog.admittedHandlers()).dispatch(event()));
        verifyNoInteractions(source,persistence);
    }
    @Test void stagedDispatchVerifiesBeforePersistence(){
        var e=event();when(source.verify(e)).thenReturn(true);
        assertEquals(NotificationEventDispatcher.Result.ACCEPTED,new NotificationEventDispatcher(catalog.stagedHandlers()).dispatch(e));
        var order=inOrder(source,persistence);
        order.verify(source).verify(e);order.verify(persistence).persistVerified(e);
    }
    @Test void rejectedSourceNeverPersists(){
        var e=event();when(source.verify(e)).thenReturn(false);
        assertThrows(IllegalArgumentException.class,()->pipeline.handle(e));
        verifyNoInteractions(persistence);
    }
    @Test void sourceFailureNeverPersists(){
        var e=event();when(source.verify(e)).thenThrow(new org.springframework.dao.TransientDataAccessResourceException("fixture"));
        assertThrows(org.springframework.dao.TransientDataAccessResourceException.class,()->pipeline.handle(e));
        verifyNoInteractions(persistence);
    }
    @Test void persistenceFailurePropagatesWithoutAcceptedDisposition(){
        var e=event();when(source.verify(e)).thenReturn(true);
        doThrow(new IllegalStateException("fixture")).when(persistence).persistVerified(e);
        assertThrows(IllegalStateException.class,()->new NotificationEventDispatcher(catalog.stagedHandlers()).dispatch(e));
    }
    @Test void unsupportedHouseholdBookingNeverCallsSource(){
        var e=new NotificationEventV4Decoder.Event(UUID.randomUUID(),NotificationEventV4Decoder.Type.BOOKING_CONFIRMED,
            Instant.EPOCH,2L,3L,4L,5L,null,6L,new NotificationEventV4Decoder.Booking(8L,6L,1L,9L));
        assertThrows(IllegalArgumentException.class,()->pipeline.handle(e));
        verifyNoInteractions(source,persistence);
    }
}
