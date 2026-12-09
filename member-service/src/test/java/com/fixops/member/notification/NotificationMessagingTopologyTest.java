package com.fixops.member.notification;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import static org.junit.jupiter.api.Assertions.*;

class NotificationMessagingTopologyTest {
    @Test void declaresExactRoutesAndBoundedRetryQueues(){
        var topology=new NotificationMessagingTopology().notificationTopology();
        var queues=topology.getDeclarablesByType(Queue.class);
        assertEquals(5,queues.size());
        var inbox=queues.stream().filter(q->q.getName().equals(NotificationMessagingTopology.INBOX)).findFirst().orElseThrow();
        assertTrue(inbox.isDurable());
        assertEquals(NotificationMessagingTopology.DEAD,inbox.getArguments().get("x-dead-letter-exchange"));
        for(int i=0;i<3;i++){
            final String name="member.notification.retry."+(i+1);
            var q=queues.stream().filter(x->x.getName().equals(name)).findFirst().orElseThrow();
            assertEquals(NotificationMessagingTopology.DELAYS.get(i),q.getArguments().get("x-message-ttl"));
            assertEquals(NotificationMessagingTopology.RETURN,q.getArguments().get("x-dead-letter-exchange"));
        }
        var bindings=topology.getDeclarablesByType(Binding.class);
        assertEquals(3,bindings.stream().filter(b->b.getExchange().equals(NotificationMessagingTopology.EVENTS)).count());
        assertEquals(8,bindings.size());
    }
    @Test void rejectsConflictingModesAndWeakCredentials(){
        assertThrows(IllegalStateException.class,()->new MessagingModeGuard(true,true,"fixops","x".repeat(48)));
        assertThrows(IllegalStateException.class,()->new MessagingModeGuard(false,true,"fixops",""));
        assertThrows(IllegalStateException.class,()->new MessagingModeGuard(true,false,"guest","x".repeat(48)));
        assertThrows(IllegalStateException.class,()->new MessagingModeGuard(true,false,"fixops",""));
        assertDoesNotThrow(()->new MessagingModeGuard(false,false,"fixops",""));
    }
}
