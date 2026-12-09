package com.fixops.workorder.common.security.client;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.response.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BookingOperationDecisionTest {
    MemberAuthorizationClient.BookingOperationDecision decision(MemberRole role,String admin,String type,String op,Long version,Long home){
        return new MemberAuthorizationClient.BookingOperationDecision(1L,2L,3L,4L,5L,"BUILDING",role,true,type,admin,op,version,home);
    }
    @Test void adminReadExactScope(){
        var d=decision(MemberRole.ADMIN,"DELEGATED","PERSONAL","BOOKING_ADMIN_READ",null,null);
        assertEquals(MemberRole.ADMIN,MemberAuthorizationClient.validateBookingOperation(d,3L,4L,5L,"BOOKING_ADMIN_READ").role());
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateBookingOperation(d,3L,4L,6L,"BOOKING_ADMIN_READ"));
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateBookingOperation(d,3L,4L,5L,"BOOKING_WRITE"));
    }
    @Test void technicianCannotAdminRead(){
        var d=decision(MemberRole.TECHNICIAN,null,"PERSONAL","BOOKING_ADMIN_READ",null,null);
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateBookingOperation(d,3L,4L,5L,"BOOKING_ADMIN_READ"));
    }
    @Test void householdRequiresVersionAndHome(){
        var d=decision(MemberRole.USER,null,"HOUSEHOLD","BOOKING_READ",7L,8L);
        assertEquals(8L,MemberAuthorizationClient.validateBookingOperation(d,3L,4L,5L,"BOOKING_READ").homeLocationId());
        var invalid=decision(MemberRole.USER,null,"HOUSEHOLD","BOOKING_READ",7L,null);
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateBookingOperation(invalid,3L,4L,5L,"BOOKING_READ"));
    }
    @Test void householdCannotStaffRead(){
        var d=decision(MemberRole.USER,null,"HOUSEHOLD","BOOKING_STAFF_READ",7L,8L);
        assertThrows(BusinessException.class,()->MemberAuthorizationClient.validateBookingOperation(d,3L,4L,5L,"BOOKING_STAFF_READ"));
    }
}
