package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HouseholdReportTargetTest {
 @Test void onlyOwnUnitOrVerifiedCommonArea(){
  assertTrue(HouseholdAuthorizationService.allowsReportTarget(10,10,"UNIT"));
  assertTrue(HouseholdAuthorizationService.allowsReportTarget(10,20,"COMMON_AREA"));
  assertFalse(HouseholdAuthorizationService.allowsReportTarget(10,20,"UNIT"));
  assertFalse(HouseholdAuthorizationService.allowsReportTarget(10,10,"COMMON_AREA"));
  assertFalse(HouseholdAuthorizationService.allowsReportTarget(10,20,"BUILDING"));
  assertFalse(HouseholdAuthorizationService.allowsReportTarget(10,20,"COMPLEX"));
  assertFalse(HouseholdAuthorizationService.allowsReportTarget(10,20,"FACTORY"));
 }
}
