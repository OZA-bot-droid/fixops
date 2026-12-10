package com.fixops.member.notification;
import com.fixops.member.service.NotificationIngressService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import tools.jackson.databind.ObjectMapper;
import java.util.UUID;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class NotificationEventConsumerTest {
    final NotificationIngressService ingress=mock(NotificationIngressService.class);
    final Channel channel=mock(Channel.class);
    final ObjectMapper json=new ObjectMapper();
    final NotificationRetryPublisher retries=mock(NotificationRetryPublisher.class);
    final NotificationEventConsumer consumer=new NotificationEventConsumer(ingress,json,retries,new NotificationEventDispatcher(java.util.List.of()));
    Message message(int version){
        String id=UUID.randomUUID().toString();
        var p=new MessageProperties();
        p.setMessageId(id);p.setContentType("application/json");p.setDeliveryTag(7);
        p.setReceivedExchange("fixops.events");p.setReceivedRoutingKey("workorder.reported");
        String body="""
            {"schemaVersion":%d,"eventId":"%s","reportId":1,"workOrderId":null,"organizationId":2,"complexId":3,"locationId":4,"reporterMemberId":5,"reporterOccupancyVersion":null,"eventType":"WORK_ORDER_REPORTED","occurredAt":"2026-12-08T00:00:00Z"}
            """.formatted(version,id);
        return new Message(body.getBytes(java.nio.charset.StandardCharsets.UTF_8),p);
    }
    @Test void acceptedEventAcknowledged() throws Exception{
        when(ingress.receiveBroker(any())).thenReturn("ACCEPTED");
        consumer.receive(message(1),channel);
        var order=inOrder(ingress,channel);
        order.verify(ingress).receiveBroker(argThat(e->e.reporterOccupancyVersion()==null));
        order.verify(channel).basicAck(7,false);
    }
    @Test void invalidVersionNeverReachesIngress() throws Exception{
        when(retries.dead(any(),eq(0),eq("INVALID_EVENT"))).thenReturn(true);
        consumer.receive(message(2),channel);
        verifyNoInteractions(ingress);
        var order=inOrder(retries,channel);
        order.verify(retries).dead(any(),eq(0),eq("INVALID_EVENT"));
        order.verify(channel).basicAck(7,false);
    }
    @Test void failedTransactionNeverAcknowledged() throws Exception{
        when(ingress.receiveBroker(any())).thenThrow(new IllegalStateException());
        consumer.receive(message(1),channel);
        verify(channel,never()).basicAck(anyLong(),anyBoolean());
        verify(channel).basicNack(7,false,true);
    }
    @Test void transientFailureRetriesBeforeAck() throws Exception{
        when(ingress.receiveBroker(any())).thenThrow(new org.springframework.dao.TransientDataAccessResourceException("db"));
        when(retries.retry(any(),eq(1))).thenReturn(true);
        consumer.receive(message(1),channel);
        var order=inOrder(ingress,retries,channel);
        order.verify(ingress).receiveBroker(any());
        order.verify(retries).retry(any(),eq(1));
        order.verify(channel).basicAck(7,false);
    }
    @Test void exhaustedRetryGoesToDeadQueue() throws Exception{
        var msg=message(1);
        msg.getMessageProperties().setReceivedExchange(NotificationMessagingTopology.RETURN);
        msg.getMessageProperties().setReceivedRoutingKey(NotificationMessagingTopology.RETURN_KEY);
        msg.getMessageProperties().setHeader(NotificationRetryPublisher.ATTEMPT,3);
        when(ingress.receiveBroker(any())).thenThrow(new org.springframework.dao.TransientDataAccessResourceException("db"));
        when(retries.dead(any(),eq(3),eq("RETRY_EXHAUSTED"))).thenReturn(true);
        consumer.receive(msg,channel);
        verify(retries,never()).retry(any(),anyInt());
        verify(retries).dead(any(),eq(3),eq("RETRY_EXHAUSTED"));
        verify(channel).basicAck(7,false);
    }
}
