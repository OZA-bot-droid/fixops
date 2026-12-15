package com.fixops.workorder.workorder.service;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient;
import com.fixops.workorder.common.response.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class AdminStatisticsServiceTest {
 @Test void invalidScopeNeverQueries(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var service=new AdminStatisticsService(db,auth,mock(StatisticsAuditService.class),mock(MemberAuthorizationClient.class));
  assertThrows(BusinessException.class,()->service.read("Bearer test",1L,0L,30));
  assertThrows(BusinessException.class,()->service.read("Bearer test",1L,null,365));
  verifyNoInteractions(db,auth);
 }
 @Test void missingAuthorizationNeverQueries(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var service=new AdminStatisticsService(db,auth,mock(StatisticsAuditService.class),mock(MemberAuthorizationClient.class));
  assertThrows(BusinessException.class,()->service.read("Bearer test",1L,2L,30));
  verify(auth).requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_READ");
  verifyNoInteractions(db);
 }
 @Test void forgedScopeNeverQueriesAndRecordsFailure(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var audit=mock(StatisticsAuditService.class);
  var service=new AdminStatisticsService(db,auth,audit,mock(MemberAuthorizationClient.class));
  var wrong=new com.fixops.workorder.common.security.dto.AuthorizationDecision(5L,6L,1L,com.fixops.workorder.common.security.domain.MemberRole.ADMIN,true,"PERSONAL",null,9L,null);
  when(auth.requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_READ")).thenReturn(wrong);
  assertThrows(BusinessException.class,()->service.read("Bearer test",1L,2L,30));
  verifyNoInteractions(db);verify(audit).record(null,null,1L,2L,30,false,"BusinessException");
 }
 private com.fixops.workorder.common.security.dto.AuthorizationDecision decision(long member,long membership,long org,Long complex){
  return new com.fixops.workorder.common.security.dto.AuthorizationDecision(member,membership,org,com.fixops.workorder.common.security.domain.MemberRole.ADMIN,true,"PERSONAL",null,complex,null);
 }
 @Test void auditRejectsCrossOrganizationAndComplexBeforeQuery(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var service=new AdminStatisticsService(db,auth,mock(StatisticsAuditService.class),mock(MemberAuthorizationClient.class));
  when(auth.requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ")).thenReturn(decision(5,6,9,2L),decision(5,6,1,9L));
  assertThrows(BusinessException.class,()->service.readAudit("Bearer test",1L,2L,null,50));
  assertThrows(BusinessException.class,()->service.readAudit("Bearer test",1L,2L,null,50));
  verifyNoInteractions(db);
 }
 @Test void auditReauthorizationFailsAfterQuery(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var service=new AdminStatisticsService(db,auth,mock(StatisticsAuditService.class),mock(MemberAuthorizationClient.class));
  when(auth.requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ")).thenReturn(decision(5,6,1,2L)).thenThrow(new BusinessException(com.fixops.workorder.common.response.ErrorCode.ORG_ACCESS_DENIED));
  assertThrows(BusinessException.class,()->service.readAudit("Bearer test",1L,2L,null,50));
  var order=inOrder(auth,db);
  order.verify(auth).requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ");
  order.verify(db).query(contains("complex_id is not distinct"),org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.RowMapper<AdminStatisticsService.AuditItem>>any(),eq(1L),eq(2L),isNull(),isNull(),eq(51));
  order.verify(auth).requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ");
 }
 @Test void auditRejectsChangedMembershipAfterQuery(){
  var db=mock(JdbcTemplate.class);var auth=mock(MemberAuthorizationService.class);var service=new AdminStatisticsService(db,auth,mock(StatisticsAuditService.class),mock(MemberAuthorizationClient.class));
  when(auth.requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ")).thenReturn(decision(5,6,1,2L),decision(5,7,1,2L));
  assertThrows(BusinessException.class,()->service.readAudit("Bearer test",1L,2L,null,50));
  verify(auth,times(2)).requireWorkOrderOperation("Bearer test",1L,2L,"STATISTICS_AUDIT_READ");
 }
}
