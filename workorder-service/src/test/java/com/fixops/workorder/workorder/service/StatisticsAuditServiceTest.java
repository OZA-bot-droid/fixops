package com.fixops.workorder.workorder.service;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class StatisticsAuditServiceTest {
 @Test void writesOnlySafeFailureMetadata(){
  var db=mock(JdbcTemplate.class);var service=new StatisticsAuditService(db);
  String sql="insert into work_order_statistics_audit(actor_id,membership_id,organization_id,complex_id,requested_days,outcome,failure_type) values (?,?,?,?,?,?,?)";
  when(db.update(sql,null,null,1L,2L,30,"FAILED","UnknownFailure")).thenReturn(1);
  service.record(null,null,1L,2L,30,false,"unsafe text");
  verify(db).update(sql,null,null,1L,2L,30,"FAILED","UnknownFailure");
 }
 @Test void unsuccessfulAuditInsertFailsClosed(){
  var db=mock(JdbcTemplate.class);
  assertThrows(IllegalStateException.class,()->new StatisticsAuditService(db).record(5L,6L,1L,null,30,true,null));
 }
}
