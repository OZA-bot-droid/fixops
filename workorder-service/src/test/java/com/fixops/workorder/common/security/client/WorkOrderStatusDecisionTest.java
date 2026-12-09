package com.fixops.workorder.common.security.client;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.response.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class WorkOrderStatusDecisionTest {
    MemberAuthorizationClient.WorkOrderOperationDecision decision(MemberRole role,String kind,String op){
        return new MemberAuthorizationClient.WorkOrderOperationDecision(1L,2L,3L,4L,"BUILDING",role,true,"PERSONAL",kind,op);
    }
    @Test void delegatedCompletionAllowed(){
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"DELEGATED","WORKORDER_COMPLETE"),3L,4L,"WORKORDER_COMPLETE").role());
    }
    @Test void technicianCannotUseAdminStatus(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.TECHNICIAN,null,"WORKORDER_ADMIN_STATUS"),3L,4L,"WORKORDER_ADMIN_STATUS"));
    }
    @Test void startResponseCannotAuthorizeCompletion(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateWorkOrderOperation(decision(MemberRole.ADMIN,"OWNER","WORKORDER_START"),3L,4L,"WORKORDER_COMPLETE"));
    }
}
