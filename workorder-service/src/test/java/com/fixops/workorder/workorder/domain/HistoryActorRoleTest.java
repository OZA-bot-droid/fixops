package com.fixops.workorder.workorder.domain;
import org.junit.jupiter.api.Test;
import java.lang.reflect.InvocationTargetException;
import static org.junit.jupiter.api.Assertions.*;
class HistoryActorRoleTest {
 private void validate(Object row) throws Exception {
  var method=row.getClass().getDeclaredMethod("requireActorRoleOnInsert");method.setAccessible(true);
  assertTrue(method.isAnnotationPresent(jakarta.persistence.PrePersist.class));
  try{method.invoke(row);}catch(InvocationTargetException e){if(e.getCause() instanceof RuntimeException r)throw r;throw e;}
 }
 @Test void legacyConstructorCannotInsertNewRolelessRows(){
  assertThrows(IllegalStateException.class,()->validate(new WorkOrderHistory(1L,null,WorkOrderStatus.REPORTED,2L)));
  assertThrows(IllegalStateException.class,()->validate(new WorkOrderAssignmentHistory(1L,null,3L,2L)));
 }
 @Test void onlyKnownRolesCanBeInserted(){
  for(String role:new String[]{"ADMIN","TECHNICIAN","USER"}){
   assertDoesNotThrow(()->validate(new WorkOrderHistory(1L,null,WorkOrderStatus.REPORTED,2L,role)));
   assertDoesNotThrow(()->validate(new WorkOrderAssignmentHistory(1L,null,3L,2L,role)));
  }
  for(String role:new String[]{"","OWNER","UNKNOWN"}){
   assertThrows(IllegalStateException.class,()->validate(new WorkOrderHistory(1L,null,WorkOrderStatus.REPORTED,2L,role)));
   assertThrows(IllegalStateException.class,()->validate(new WorkOrderAssignmentHistory(1L,null,3L,2L,role)));
  }
 }
}
