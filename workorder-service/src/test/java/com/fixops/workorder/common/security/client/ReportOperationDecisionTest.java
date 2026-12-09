package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.response.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReportOperationDecisionTest {
    private MemberAuthorizationClient.ReportOperationDecision decision(MemberRole role,String kind,String op,Long complex){
        return new MemberAuthorizationClient.ReportOperationDecision(1L,2L,3L,complex,"BUILDING",role,true,"PERSONAL",kind,op);
    }
    @Test void delegatedReadAllowed(){
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateReportOperation(decision(MemberRole.ADMIN,"DELEGATED","REPORT_READ",4L),3L,4L,"REPORT_READ").role());
    }
    @Test void technicianReadAllowed(){
        assertEquals(MemberRole.TECHNICIAN,MemberAuthorizationClient.validateReportOperation(decision(MemberRole.TECHNICIAN,null,"REPORT_READ",4L),3L,4L,"REPORT_READ").role());
    }
    @Test void technicianManageDenied(){
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateReportOperation(decision(MemberRole.TECHNICIAN,null,"REPORT_MANAGE",4L),3L,4L,"REPORT_MANAGE"));
    }
    @Test void mismatchedScopeOrOperationDenied(){
        var d=decision(MemberRole.ADMIN,"OWNER","REPORT_READ",4L);
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateReportOperation(d,3L,5L,"REPORT_READ"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateReportOperation(d,3L,4L,"REPORT_MANAGE"));
    }
}
