package com.fixops.member.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationV4AssetReadServiceTest {
    private final NotificationV4CandidateInbox inbox=mock(NotificationV4CandidateInbox.class);
    private final NotificationSourceVerificationClient source=mock(NotificationSourceVerificationClient.class);
    private final NotificationV4AssetReadService service=new NotificationV4AssetReadService(inbox,source);
    private final NotificationV4CandidateInbox.Scope scope=new NotificationV4CandidateInbox.Scope(1,2,3,4L);
    private NotificationV4CandidateInbox.Row row(long id){
        return new NotificationV4CandidateInbox.Row(id,UUID.randomUUID(),"ASSET_REGISTERED",6,4L,5L,Instant.EPOCH,null);
    }
    @Test void listsOnlySourceVerifiedAndStillEligibleRows(){
        var a=row(3);var b=row(2);var c=row(1);
        when(inbox.assetCandidates(scope,null,20,false)).thenReturn(List.of(a,b,c));
        when(source.verify(any())).thenReturn(true,false,true);
        when(inbox.findAsset(scope,3)).thenReturn(a);
        when(inbox.findAsset(scope,1)).thenReturn(null);
        var page=service.list(scope,null,20,false);
        assertEquals(List.of(a),page.items());assertNull(page.nextCursor());
        verify(source,times(3)).verify(any());
        verify(inbox,never()).markVerifiedAssets(any(),anyList(),anyBoolean());
    }
    @Test void sourceOutageFailsRatherThanReportingFalseZero(){
        when(inbox.assetCandidates(scope,null,20,true)).thenReturn(List.of(row(1)));
        when(source.verify(any())).thenThrow(new TransientDataAccessResourceException("fixture"));
        assertThrows(TransientDataAccessResourceException.class,()->service.unreadCount(scope));
    }
    @Test void readMutationRequiresSourceAndLiveScope(){
        var a=row(1);
        when(inbox.findAsset(scope,1)).thenReturn(a,a);
        when(source.verify(any())).thenReturn(true);
        service.markRead(scope,1);
        verify(inbox).markVerifiedAssets(scope,List.of(a),true);
    }
    @Test void revokedScopeNeverMarksRead(){
        var a=row(1);
        when(inbox.findAsset(scope,1)).thenReturn(a,null);
        when(source.verify(any())).thenReturn(true);
        assertThrows(ResponseStatusException.class,()->service.markRead(scope,1));
        verify(inbox,never()).markVerifiedAssets(any(),anyList(),anyBoolean());
    }
    @Test void sourceMismatchNeverMarksRead(){
        when(inbox.findAsset(scope,1)).thenReturn(row(1));
        when(source.verify(any())).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->service.markRead(scope,1));
        verify(inbox,never()).markVerifiedAssets(any(),anyList(),anyBoolean());
    }
    @Test void allReadPassesOnlyVerifiedUnreadRows(){
        var a=row(2);var b=row(1);
        when(inbox.assetCandidates(scope,null,20,true)).thenReturn(List.of(a,b));
        when(source.verify(any())).thenReturn(true,false);
        when(inbox.findAsset(scope,2)).thenReturn(a);
        when(inbox.markVerifiedAssets(scope,List.of(a),false)).thenReturn(1);
        assertEquals(1,service.markAllRead(scope));
    }
    @Test void cursorUsesLastReturnedVerifiedRow(){
        var a=row(3);var b=row(2);
        when(inbox.assetCandidates(scope,null,20,false)).thenReturn(List.of(a,b));
        when(source.verify(any())).thenReturn(true);
        when(inbox.findAsset(scope,3)).thenReturn(a);
        when(inbox.findAsset(scope,2)).thenReturn(b);
        var page=service.list(scope,null,1,false);
        assertEquals(List.of(a),page.items());assertEquals(3L,page.nextCursor());
    }
}
