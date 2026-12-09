package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HouseholdManualProfileTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final RosterCrypto crypto=mock(RosterCrypto.class);
    final HouseholdOccupancyProfileService service=new HouseholdOccupancyProfileService(db,crypto);
    @Test void nameOnlyIsEncryptedAndStored(){
        when(db.queryForObject(contains("select exists"),eq(Boolean.class),eq(2L),eq(3L),eq("101"),eq("1001"),eq(5L))).thenReturn(false);
        when(crypto.encryptProfile(4,1,"name","Fixture")).thenReturn("cipher");
        when(db.update(contains("insert into household_occupancy_profiles"),eq(4L),eq(1L),eq("cipher"),isNull(),eq(1L),eq(1L))).thenReturn(1);
        service.linkManual(1,2,3,4,1,5,"101","1001"," Fixture ",null);
        verify(crypto).encryptProfile(4,1,"name","Fixture");
        verify(db).update(contains("HOUSEHOLD_PROFILE_MANUAL_LINK"),eq(1L),eq("4"),eq(2L));
    }
    @Test void activeRosterRejectsManual(){
        when(db.queryForObject(contains("select exists"),eq(Boolean.class),eq(2L),eq(3L),eq("101"),eq("1001"),eq(5L))).thenReturn(true);
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.linkManual(1,2,3,4,1,5,"101","1001","Fixture",null)).getStatusCode().value());
        verifyNoInteractions(crypto);
    }
    @Test void emptyInputRejected(){
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.linkManual(1,2,3,4,1,5,"101","1001"," ",null)).getStatusCode().value());
        verifyNoInteractions(db,crypto);
    }
    @Test void invalidContactRejected(){
        when(crypto.normalize("12345")).thenThrow(new IllegalArgumentException());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.linkManual(1,2,3,4,1,5,"101","1001",null,"12345")).getStatusCode().value());
        verifyNoInteractions(db);
    }
}
