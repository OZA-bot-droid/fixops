package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SessionManagementAuditTest {
    final AuthService auth=mock(AuthService.class);
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final SessionManagementService service=new SessionManagementService(auth,db);
    final UUID sid=UUID.randomUUID(), target=UUID.randomUUID(), extra=UUID.randomUUID();
    final String sql="insert into audit_logs(actor_id,operation,target_type,target_id) values (?,?,?,?)";
    @Test void singleAudit(){when(auth.revokeOtherSession(7L,sid,"cookie",target)).thenReturn(target);assertEquals(1,service.revokeOne(7L,sid,"cookie",target));verify(db).update(sql,7L,"SESSION_REVOKE_OTHER","auth_session",target.toString());}
    @Test void bulkAuditEachTarget(){when(auth.revokeOtherSessions(7L,sid,"cookie")).thenReturn(List.of(target,extra));assertEquals(2,service.revokeOthers(7L,sid,"cookie"));verify(db).update(sql,7L,"SESSION_REVOKE_OTHERS","auth_session",target.toString());verify(db).update(sql,7L,"SESSION_REVOKE_OTHERS","auth_session",extra.toString());verifyNoMoreInteractions(db);}
    @Test void emptyBulkNoAudit(){when(auth.revokeOtherSessions(7L,sid,"cookie")).thenReturn(List.of());assertEquals(0,service.revokeOthers(7L,sid,"cookie"));verifyNoInteractions(db);}
    @Test void failureNoAudit(){when(auth.revokeOtherSession(7L,sid,"cookie",target)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND"));assertThrows(ResponseStatusException.class,()->service.revokeOne(7L,sid,"cookie",target));verifyNoInteractions(db);}
}
