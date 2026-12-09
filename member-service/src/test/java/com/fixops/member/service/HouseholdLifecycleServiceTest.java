package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class HouseholdLifecycleServiceTest {
 @Test void invalidInputNeverTouchesDatabase(){
  var db=mock(JdbcTemplate.class);var accounts=mock(HouseholdAccountService.class);var asset=mock(AssetUnitClient.class);var encoder=mock(PasswordEncoder.class);var auth=mock(AuthService.class);
  var service=new HouseholdLifecycleService(db,accounts,asset,encoder,auth);
  assertEquals(400,assertThrows(ResponseStatusException.class,()->service.activate("hh-1-2-3","invalid","long-password")).getStatusCode().value());
  verifyNoInteractions(db,accounts,asset,encoder,auth);
 }
 @Test void passwordMustFitBcryptByteLimit(){
  assertTrue(HouseholdLifecycleService.validPassword("long-password"));
  assertFalse(HouseholdLifecycleService.validPassword("short"));
  assertFalse(HouseholdLifecycleService.validPassword("가".repeat(25)));
 }
 @Test void resetRequiresScopedAdminBeforeMutation(){
  var db=mock(JdbcTemplate.class);var accounts=mock(HouseholdAccountService.class);var asset=mock(AssetUnitClient.class);var encoder=mock(PasswordEncoder.class);var auth=mock(AuthService.class);
  doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED")).when(accounts).scope(1,2,3,"HOUSEHOLD_RESET");
  var service=new HouseholdLifecycleService(db,accounts,asset,encoder,auth);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->service.reset(1,2,3,4)).getStatusCode().value());
  verify(accounts).scope(1,2,3,"HOUSEHOLD_RESET");
  verifyNoInteractions(db,asset,encoder,auth);
 }
}
