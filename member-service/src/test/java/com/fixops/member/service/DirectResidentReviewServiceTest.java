package com.fixops.member.service;
import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class DirectResidentReviewServiceTest {
    JdbcTemplate db; AssetUnitClient asset; RosterCrypto crypto; AuthService auth; DirectResidentReviewService service;
    @BeforeEach void setup(){db=mock(JdbcTemplate.class);asset=mock(AssetUnitClient.class);crypto=mock(RosterCrypto.class);auth=mock(AuthService.class);service=new DirectResidentReviewService(db,asset,crypto,auth);}
    void scope(){when(db.queryForObject(contains("complex_managements"),eq(Boolean.class),eq(10L),eq(20L))).thenReturn(true);when(db.queryForObject(contains("access_scope='ADMIN'"),eq(Boolean.class),eq(1L),eq(10L),eq(20L))).thenReturn(true);}
    void row(long member,String status){when(db.queryForList(contains("from direct_resident_applications where id="),eq(30L),eq(10L),eq(20L))).thenReturn(List.of(Map.of("member_id",member,"status",status)));}
    @Test void inactiveScope(){var e=assertThrows(ResponseStatusException.class,()->service.pending(1,10,20,0,20));assertEquals(404,e.getStatusCode().value());verifyNoInteractions(asset,crypto,auth);}
    @Test void nonAdmin(){when(db.queryForObject(contains("complex_managements"),eq(Boolean.class),eq(10L),eq(20L))).thenReturn(true);var e=assertThrows(ResponseStatusException.class,()->service.pending(1,10,20,0,20));assertEquals(403,e.getStatusCode().value());verifyNoInteractions(asset,crypto,auth);}
    @Test void noSelfApproval(){scope();row(1,"PENDING_REVIEW");var e=assertThrows(ResponseStatusException.class,()->service.decide(1,10,20,30,true,true,"Name","01012345678"));assertEquals(403,e.getStatusCode().value());verifyNoInteractions(asset,crypto,auth);}
    @Test void noRepeatedDecision(){scope();row(2,"APPROVED");var e=assertThrows(ResponseStatusException.class,()->service.decide(1,10,20,30,false,false,null,null));assertEquals(409,e.getStatusCode().value());verifyNoInteractions(asset,crypto,auth);}
    @Test void confirmationRequired(){scope();row(2,"PENDING_REVIEW");var e=assertThrows(ResponseStatusException.class,()->service.decide(1,10,20,30,true,false,"Name","01012345678"));assertEquals(400,e.getStatusCode().value());verifyNoInteractions(asset,crypto,auth);}
    @Test void rejectionOnly(){scope();row(2,"PENDING_REVIEW");when(db.update(contains("update direct_resident_applications"),eq("REJECTED"),eq(1L),eq(30L))).thenReturn(1);assertEquals("REJECTED",service.decide(1,10,20,30,false,false,null,null).get("status"));verify(db).update(contains("insert into audit_logs"),eq(1L),eq("DIRECT_RESIDENT_REJECT"),eq("30"),eq(10L),eq("REJECTED"));verifyNoInteractions(asset,crypto,auth);}
}
