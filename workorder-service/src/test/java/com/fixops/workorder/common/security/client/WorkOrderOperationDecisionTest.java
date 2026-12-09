package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.response.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkOrderOperationDecisionTest {
    private MemberAuthorizationClient.WorkOrderOperationDecision decision(MemberRole role,String kind,String op,Long complex){
        return new MemberAuthorizationClient.WorkOrderOperationDecision(1L,2L,3L,complex,"BUILDING",role,true,"PERSONAL",kind,op);
    }
    @Test void delegatedCreateAllowed(){
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"DELEGATED","WORKORDER_CREATE_FROM_REPORT",4L),3L,4L,"WORKORDER_CREATE_FROM_REPORT").role());
    }
    @Test void technicianCreateAllowed(){
        assertEquals(MemberRole.TECHNICIAN,MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.TECHNICIAN,null,"WORKORDER_CREATE",4L),3L,4L,"WORKORDER_CREATE").role());
    }
    @Test void technicianCannotUseAdminList(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.TECHNICIAN,null,"WORKORDER_ADMIN_READ",4L),3L,4L,"WORKORDER_ADMIN_READ"));
    }
    @Test void mismatchedScopeOperationOrRoleDenied(){
        var d=decision(MemberRole.ADMIN,"OWNER","WORKORDER_READ",4L);
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(d,3L,5L,"WORKORDER_READ"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(d,3L,4L,"WORKORDER_CREATE"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.USER,null,"WORKORDER_READ",4L),3L,4L,"WORKORDER_READ"));
    }
    @Test void unknownOperationDenied(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"OWNER","WORKORDER_ASSIGN",4L),3L,4L,"WORKORDER_ASSIGN"));
    }
    @Test void statisticsOnlyExactAdminScope(){
        var admin=decision(MemberRole.ADMIN,"DELEGATED","STATISTICS_READ",4L);
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateWorkOrderOperation(admin,3L,4L,"STATISTICS_READ").role());
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(admin,3L,5L,"STATISTICS_READ"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.TECHNICIAN,null,"STATISTICS_READ",4L),3L,4L,"STATISTICS_READ"));
    }
    @Test void statisticsAuditRejectsDelegatesAndOtherOperations(){
        String op="STATISTICS_AUDIT_READ";
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"OWNER",op,4L),3L,4L,op).role());
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"DELEGATED",op,4L),3L,4L,op));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"OWNER","STATISTICS_READ",4L),3L,4L,op));
    }
}
