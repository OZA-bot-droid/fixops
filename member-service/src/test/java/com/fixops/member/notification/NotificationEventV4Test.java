package com.fixops.member.notification;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.ObjectMapper;
import com.fixops.member.service.NotificationIngressService;
import com.rabbitmq.client.Channel;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationEventV4Test {
    final ObjectMapper json=new ObjectMapper();
    static final String ID="12345678-1234-4234-8234-123456789abc";
    Message message(String source,String type,String resource,String route,String subject){
        var p=new MessageProperties();
        p.setMessageId(ID);p.setContentType("application/json");p.setDeliveryTag(7);
        p.setReceivedExchange("fixops.events");p.setReceivedRoutingKey(route);
        String body="""
          {"schemaVersion":4,"eventId":"%s","sourceService":"%s","eventType":"%s",
          "occurredAt":"2026-12-10T00:00:00Z","organizationId":"2","complexId":"3","locationId":null,
          "resourceType":"%s","resourceId":"9223372036854775807","operationId":null,"actorMemberId":"5","subject":%s}
          """.formatted(ID,source,type,resource,subject);
        return new Message(body.getBytes(StandardCharsets.UTF_8),p);
    }
    Message inventory(){return message("INVENTORY","INVENTORY_REQUESTED","PART_REQUEST","notification.v4.inventory.requested","{\"requesterMemberId\":\"5\"}");}
    NotificationEventV4Decoder.Event decode(Message m){return NotificationEventV4Decoder.decode(json.readTree(m.getBody()),m);}
    @Test void decodesExactBigintAndTypedSubject(){
        var e=decode(inventory());assertEquals(Long.MAX_VALUE,e.resourceId());
        assertEquals(new NotificationEventV4Decoder.Requester(5),e.subject());
    }
    @Test void rejectsWrongRouteAndMessageIdentity(){
        var m=inventory();m.getMessageProperties().setReceivedRoutingKey("workorder.reported");
        assertThrows(IllegalArgumentException.class,()->decode(m));
        var other=inventory();other.getMessageProperties().setMessageId("wrong");
        assertThrows(IllegalArgumentException.class,()->decode(other));
    }
    @Test void rejectsUnknownSubjectAndSourceMismatch(){
        assertThrows(IllegalArgumentException.class,()->decode(message("INVENTORY","INVENTORY_REQUESTED","PART_REQUEST","notification.v4.inventory.requested","{\"requesterMemberId\":\"5\",\"recipient\":\"9\"}")));
        assertThrows(IllegalArgumentException.class,()->decode(message("ASSET","INVENTORY_REQUESTED","PART_REQUEST","notification.v4.inventory.requested","{\"requesterMemberId\":\"5\"}")));
    }
    @Test void bookingRequiresCompleteOccupancySnapshot(){
        assertThrows(IllegalArgumentException.class,()->decode(message("WORKORDER","BOOKING_CONFIRMED","BOOKING","notification.v4.workorder.booking-confirmed","{\"workOrderId\":\"4\",\"requesterMemberId\":\"5\",\"requesterOccupancyVersion\":\"2\",\"requesterHomeLocationId\":null}")));
    }
    @Test void validV4CannotReachLegacyIngressOrBeAcknowledgedBeforeDeadTransfer() throws Exception{
        var ingress=mock(NotificationIngressService.class);var retries=mock(NotificationRetryPublisher.class);var channel=mock(Channel.class);
        when(retries.dead(any(),eq(0),eq("UNSUPPORTED_V4_EVENT"))).thenReturn(true);
        new NotificationEventConsumer(ingress,json,retries,new NotificationEventDispatcher(java.util.List.of())).receive(inventory(),channel);
        verifyNoInteractions(ingress);
        var order=inOrder(retries,channel);order.verify(retries).dead(any(),eq(0),eq("UNSUPPORTED_V4_EVENT"));order.verify(channel).basicAck(7,false);
    }
}
