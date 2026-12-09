package com.fixops.workorder.common.security.client;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.security.domain.MemberRole;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AssignmentOperationDecisionTest {
    MemberAuthorizationClient.AssignmentOperationDecision decision(String role,String adminKind,List<String> codes){
        return new MemberAuthorizationClient.AssignmentOperationDecision(true,5L,6L,20L,30L,"BUILDING",role,adminKind,"PERSONAL",codes,70L);
    }
    @Test void delegatedAllowed(){
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateAssignmentOperation(decision("ADMIN","DELEGATED",List.of("WORKORDER_ASSIGN")),20L,30L,70L).role());
    }
    @Test void mismatchedTargetOrScopeDenied(){
        var d=decision("ADMIN","OWNER",List.of("WORKORDER_ASSIGN"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateAssignmentOperation(d,20L,30L,71L));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateAssignmentOperation(d,20L,31L,70L));
    }
    @Test void wrongRoleOrPermissionDenied(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateAssignmentOperation(decision("TECHNICIAN",null,List.of("WORKORDER_ASSIGN")),20L,30L,70L));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateAssignmentOperation(decision("ADMIN","OWNER",List.of("WORKORDER_READ")),20L,30L,70L));
    }
}
