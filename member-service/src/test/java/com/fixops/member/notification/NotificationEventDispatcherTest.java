package com.fixops.member.notification;

import java.util.List;
import org.junit.jupiter.api.Test;
import com.fixops.member.service.NotificationIngressService;
import com.rabbitmq.client.Channel;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationEventDispatcherTest {
    final NotificationEventV4Test fixture=new NotificationEventV4Test();
    final NotificationEventV4Decoder.Event event=fixture.decode(fixture.inventory());
    NotificationEventHandler handler(){
        var h=mock(NotificationEventHandler.class);
        when(h.type()).thenReturn(NotificationEventV4Decoder.Type.INVENTORY_REQUESTED);
        return h;
    }
    @Test void emptyRegistryRejectsEveryCandidate(){
        var dispatcher=new NotificationEventDispatcher(List.of());
        for(var type:NotificationEventV4Decoder.Type.values()){
            var e=new NotificationEventV4Decoder.Event(event.eventId(),type,event.occurredAt(),event.organizationId(),
                event.complexId(),event.locationId(),event.resourceId(),event.operationId(),event.actorMemberId(),event.subject());
            assertEquals(NotificationEventDispatcher.Result.UNSUPPORTED,dispatcher.dispatch(e));
        }
    }
    @Test void duplicateHandlerFailsStartup(){
        assertThrows(IllegalStateException.class,()->new NotificationEventDispatcher(List.of(handler(),handler())));
    }
    @Test void exactTypeDispatchesOnlyMatchingHandler(){
        var h=handler();var d=new NotificationEventDispatcher(List.of(h));
        assertEquals(NotificationEventDispatcher.Result.ACCEPTED,d.dispatch(event));
        verify(h).handle(event);
    }
    @Test void handlerFailurePropagates(){
        var h=handler();doThrow(new IllegalStateException("failure")).when(h).handle(event);
        assertThrows(IllegalStateException.class,()->new NotificationEventDispatcher(List.of(h)).dispatch(event));
    }
    @Test void consumerAcknowledgesAfterHandlerReturns() throws Exception{
        var h=handler();var ingress=mock(NotificationIngressService.class);
        var retries=mock(NotificationRetryPublisher.class);var channel=mock(Channel.class);
        var consumer=new NotificationEventConsumer(ingress,fixture.json,retries,new NotificationEventDispatcher(List.of(h)));
        consumer.receive(fixture.inventory(),channel);
        var order=inOrder(h,channel);
        order.verify(h).handle(event);order.verify(channel).basicAck(7,false);
        verifyNoInteractions(ingress,retries);
    }
    @Test void transientHandlerFailureRetriesBeforeAcknowledgment() throws Exception{
        var h=handler();doThrow(new org.springframework.dao.TransientDataAccessResourceException("db")).when(h).handle(event);
        var ingress=mock(NotificationIngressService.class);var retries=mock(NotificationRetryPublisher.class);var channel=mock(Channel.class);
        when(retries.retry(any(),eq(1))).thenReturn(true);
        new NotificationEventConsumer(ingress,fixture.json,retries,new NotificationEventDispatcher(List.of(h))).receive(fixture.inventory(),channel);
        var order=inOrder(h,retries,channel);
        order.verify(h).handle(event);order.verify(retries).retry(any(),eq(1));order.verify(channel).basicAck(7,false);
        verifyNoInteractions(ingress);
    }
    @Test void permanentHandlerFailureGoesToDeadQueue() throws Exception{
        var h=handler();doThrow(new IllegalStateException("failure")).when(h).handle(event);
        var ingress=mock(NotificationIngressService.class);var retries=mock(NotificationRetryPublisher.class);var channel=mock(Channel.class);
        when(retries.dead(any(),eq(0),eq("PROCESSING_FAILURE"))).thenReturn(true);
        new NotificationEventConsumer(ingress,fixture.json,retries,new NotificationEventDispatcher(List.of(h))).receive(fixture.inventory(),channel);
        var order=inOrder(h,retries,channel);
        order.verify(h).handle(event);order.verify(retries).dead(any(),eq(0),eq("PROCESSING_FAILURE"));order.verify(channel).basicAck(7,false);
        verifyNoInteractions(ingress);
    }
}
