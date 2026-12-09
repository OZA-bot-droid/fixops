package com.fixops.workorder.report;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.dto.AuthorizationScope;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.report.domain.Report;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReportHomeScopeTest {
 @Test void commonAreaTargetIsDistinctFromHome(){
  var d=new AuthorizationDecision(1L,2L,3L,MemberRole.USER,true,"HOUSEHOLD",4L,5L,6L,7L);
  assertTrue(d.matchesResource(new AuthorizationScope(3L,5L,6L)));
  assertFalse(d.matchesResource(new AuthorizationScope(3L,5L,7L)));
  var r=Report.builder().locationId(6L).build();
  r.bindOccupancy(d.occupancyVersion(),d.homeLocationId());
  assertEquals(7L,r.getReporterHomeLocationId());
  assertEquals(6L,r.getLocationId());
 }
 @Test void missingHomeFailsClosed(){
  var d=new AuthorizationDecision(1L,2L,3L,MemberRole.USER,true,"HOUSEHOLD",4L,5L,6L);
  assertFalse(d.validOccupancy());
  assertThrows(IllegalArgumentException.class,()->Report.builder().build().bindOccupancy(4L,null));
 }
 @Test void personalHasNoHome(){
  var d=new AuthorizationDecision(1L,2L,3L,MemberRole.USER,true);
  assertTrue(d.validOccupancy());
  assertThrows(IllegalArgumentException.class,()->Report.builder().build().bindOccupancy(null,7L));
 }
}
