package com.fixops.member.notification;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class NotificationV4AssetAdmissionTest {
    @Test void requiresAllRuntimeGates(){
        String key="x".repeat(48);
        assertThrows(IllegalStateException.class,()->new NotificationV4AssetAdmission(false,true,true,key));
        assertThrows(IllegalStateException.class,()->new NotificationV4AssetAdmission(true,false,true,key));
        assertThrows(IllegalStateException.class,()->new NotificationV4AssetAdmission(true,true,false,key));
        assertThrows(IllegalStateException.class,()->new NotificationV4AssetAdmission(true,true,true,""));
        assertDoesNotThrow(()->new NotificationV4AssetAdmission(true,true,true,key));
    }
    @Test void registersOnlyAssetRouteAndHandler(){
        var config=new NotificationV4AssetAdmission(true,true,true,"x".repeat(48));
        var binding=config.assetNotificationV4Binding();
        assertEquals(NotificationMessagingTopology.INBOX,binding.getDestination());
        assertEquals(NotificationMessagingTopology.EVENTS,binding.getExchange());
        assertEquals("notification.v4.asset.registered",binding.getRoutingKey());
        var pipeline=mock(NotificationV4HandlerPipeline.class);
        var handler=config.assetNotificationV4Handler(pipeline);
        assertEquals(NotificationEventV4Decoder.Type.ASSET_REGISTERED,handler.type());
        assertThrows(IllegalArgumentException.class,()->handler.handle(null));
        verifyNoInteractions(pipeline);
    }
}
