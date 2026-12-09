package com.fixops.member.notification;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class NotificationRetryPublisherTest {
    final RabbitTemplate rabbit=mock(RabbitTemplate.class);
    final NotificationRetryPublisher retries=new NotificationRetryPublisher(rabbit);
    Message source(){
        var p=new MessageProperties();
        p.setContentType("application/json");p.setContentEncoding("UTF-8");p.setMessageId("event");
        p.setReceivedExchange(NotificationMessagingTopology.EVENTS);
        return new Message(new byte[]{1,2},p);
    }
    @Test void retryKeepsBodyAndIdentityAndRequiresConfirm() throws Exception{
        var source=source();
        doAnswer(inv->{
            Message msg=inv.getArgument(2);
            assertArrayEquals(source.getBody(),msg.getBody());
            assertEquals("event",msg.getMessageProperties().getMessageId());
            assertEquals(1,msg.getMessageProperties().getHeaders().get(NotificationRetryPublisher.ATTEMPT));
            assertEquals(MessageDeliveryMode.PERSISTENT,msg.getMessageProperties().getDeliveryMode());
            CorrelationData c=inv.getArgument(3);
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(eq(NotificationMessagingTopology.RETRY),eq("retry.1"),any(Message.class),any(CorrelationData.class));
        assertTrue(retries.retry(source,1));
    }
    @Test void returnedMessageIsFailureEvenWithAck() throws Exception{
        doAnswer(inv->{
            CorrelationData c=inv.getArgument(3);
            c.setReturned(new ReturnedMessage(inv.getArgument(2),312,"NO_ROUTE",NotificationMessagingTopology.RETRY,"retry.1"));
            c.getFuture().complete(new CorrelationData.Confirm(true,null));
            return null;
        }).when(rabbit).send(anyString(),anyString(),any(Message.class),any(CorrelationData.class));
        assertFalse(retries.retry(source(),1));
    }
    @Test void invalidRetryCounterRejected(){
        var msg=source();
        assertEquals(0,NotificationRetryPublisher.attempt(msg));
        msg.getMessageProperties().setHeader(NotificationRetryPublisher.ATTEMPT,1);
        assertThrows(IllegalArgumentException.class,()->NotificationRetryPublisher.attempt(msg));
        msg.getMessageProperties().setReceivedExchange(NotificationMessagingTopology.RETURN);
        assertEquals(1,NotificationRetryPublisher.attempt(msg));
        msg.getMessageProperties().setHeader(NotificationRetryPublisher.ATTEMPT,4);
        assertThrows(IllegalArgumentException.class,()->NotificationRetryPublisher.attempt(msg));
    }
}
