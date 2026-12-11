package com.fixops.member.service;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class HouseholdBatchServiceTest {
 @Test void unauthorizedCannotPreviewOrSubmit(){
  var db=mock(JdbcTemplate.class);var accounts=mock(HouseholdAccountService.class);var asset=mock(AssetUnitClient.class);var events=mock(ApplicationEventPublisher.class);
  doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN)).when(accounts).scope(1L,2L,3L,"HOUSEHOLD_GENERATE");
  var service=new HouseholdBatchService(db,accounts,asset,events);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->service.preview(1,2,3)).getStatusCode().value());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->service.submit(1,2,3,UUID.randomUUID())).getStatusCode().value());
  verifyNoInteractions(db,asset,events);
 }
 @Test void previewRejectsEmptyAssetInventory(){
  var db=mock(JdbcTemplate.class);var accounts=mock(HouseholdAccountService.class);var asset=mock(AssetUnitClient.class);
  when(asset.directUnits(2,3)).thenReturn(List.of());
  var service=new HouseholdBatchService(db,accounts,asset,mock(ApplicationEventPublisher.class));
  assertEquals(409,assertThrows(ResponseStatusException.class,()->service.preview(1,2,3)).getStatusCode().value());
  verifyNoInteractions(db);
 }
 @Test void terminalJobsAreNotActive(){
  for(String status:List.of("COMPLETED","PARTIALLY_COMPLETED","FAILED","CANCELLED"))assertFalse(HouseholdBatchService.active(Map.of("status",status)));
  for(String status:List.of("PENDING","RUNNING"))assertTrue(HouseholdBatchService.active(Map.of("status",status)));
 }
}
