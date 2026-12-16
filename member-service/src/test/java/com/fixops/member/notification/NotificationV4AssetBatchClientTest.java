package com.fixops.member.notification;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class NotificationV4AssetBatchClientTest {
    final NotificationV4AssetBatchClient.Item one=new NotificationV4AssetBatchClient.Item(5L,6L);
    final NotificationV4AssetBatchClient.Item two=new NotificationV4AssetBatchClient.Item(7L,8L);
    final NotificationV4AssetBatchClient.Check request=new NotificationV4AssetBatchClient.Check(1L,2L,3L,4L,List.of(one,two));
    NotificationV4AssetBatchClient.Result result(long member,long membership,long organization,Long complex,List<NotificationV4AssetBatchClient.Item> items){
        return new NotificationV4AssetBatchClient.Result(member,membership,organization,complex,items);
    }
    @Test void acceptsExactSubset(){assertEquals(Set.of(two),NotificationV4AssetBatchClient.validated(request,result(1,2,3,4L,List.of(two))));}
    @Test void displayNamesOnlyFollowExactVerifiedIdentity(){
        var response=new NotificationV4AssetBatchClient.Result(1L,2L,3L,4L,List.of(two),java.util.Map.of("5","숨김","7","설비"));
        var verified=NotificationV4AssetBatchClient.validated(request,response);
        assertEquals(Set.of(two),verified);
        assertEquals("설비",NotificationVerifiedItems.nameFor(verified,two));
        assertNull(NotificationVerifiedItems.nameFor(verified,one));
        assertNull(NotificationVerifiedItems.nameFor(verified,new NotificationV4AssetBatchClient.Item(7L,99L)));
    }
    @Test void rejectsChangedIdentityAndScope(){
        for(var bad:List.of(result(9,2,3,4L,List.of(one)),result(1,9,3,4L,List.of(one)),result(1,2,9,4L,List.of(one)),result(1,2,3,null,List.of(one))))
            assertThrows(ResponseStatusException.class,()->NotificationV4AssetBatchClient.validated(request,bad));
    }
    @Test void rejectsUnexpectedOrRepeatedResource(){
        for(var bad:List.of(List.of(one,one),List.of(new NotificationV4AssetBatchClient.Item(5L,99L))))
            assertThrows(ResponseStatusException.class,()->NotificationV4AssetBatchClient.validated(request,result(1,2,3,4L,bad)));
    }
}
