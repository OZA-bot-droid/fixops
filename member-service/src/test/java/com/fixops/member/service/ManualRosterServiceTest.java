package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ManualRosterServiceTest {
    JdbcTemplate db;
    RosterCrypto crypto;
    AssetUnitClient asset;
    ManualRosterService service;

    @BeforeEach void setup() {
        db = mock(JdbcTemplate.class);
        crypto = mock(RosterCrypto.class);
        asset = mock(AssetUnitClient.class);
        service = new ManualRosterService(db, crypto, asset);
    }

    private void scope(boolean admin) {
        when(db.queryForList(contains("select organization_id from complex_managements"), eq(20L)))
            .thenReturn(List.of(Map.of("organization_id", 10L)));
        when(db.queryForObject(contains("from complex_managements m"), eq(Boolean.class), eq(10L), eq(20L))).thenReturn(true);
        when(db.queryForObject(eq(AdminPermissionPolicy.CHECK), eq(Boolean.class), eq("ROSTER_WRITE"), eq(20L), eq(10L), eq(1L))).thenReturn(admin);
    }

    @Test void invalidScopeIdIsRejectedBeforeDatabaseAccess() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> service.registerManual(1, 0, "101", "1001", "Fixture", "01012345678")).getStatusCode().value());
        verifyNoInteractions(db, crypto, asset);
    }

    @Test void nonAdminCannotCreateRosterEntry() {
        scope(false);
        assertEquals(403, assertThrows(ResponseStatusException.class,
            () -> service.registerManual(1, 20, "101", "1001", "Fixture", "01012345678")).getStatusCode().value());
        verifyNoInteractions(crypto, asset);
    }

    @Test void createsEncryptedRosterEntryWithoutGrantingAccountAccess() {
        scope(true);
        when(crypto.normalize("01012345678")).thenReturn("01012345678");
        when(asset.resolve(10, 20, "101", "1001")).thenReturn(Optional.of(30L));
        when(db.queryForList(contains("select id from resident_rosters"), eq(20L), eq(10L)))
            .thenReturn(List.of(Map.of("id", 40L)));
        when(crypto.lookup(40, "01012345678")).thenReturn("lookup");
        when(crypto.encrypt(40, "01012345678")).thenReturn("encrypted");
        when(db.queryForList(contains("insert into roster_entries"), eq(40L), eq("101"), eq("1001"), eq("Fixture"), eq("encrypted"), eq("lookup"), eq(30L)))
            .thenReturn(List.of(Map.of("id", 50L)));
        assertEquals(Map.of("id", 50L, "status", "ACTIVE"), service.registerManual(1, 20, "101", "1001", "Fixture", "01012345678"));
        verify(db).update(contains("update resident_rosters set version"), eq(40L));
        verify(db).update(contains("ROSTER_MANUAL_CREATE"), eq(1L), eq("50"), eq(10L));
        // Exact set of write statements and their destinations; no membership or auth writes.
        var writes = mockingDetails(db).getInvocations().stream()
            .filter(i -> i.getMethod().getName().equals("update") ||
                (i.getMethod().getName().equals("queryForList") && ((String)i.getArgument(0)).stripLeading().startsWith("insert")))
            .map(i -> ((String)i.getArgument(0)).stripLeading()).toList();
        assertEquals(4, writes.size());
        assertTrue(writes.stream().allMatch(sql -> sql.startsWith("insert into resident_rosters") || sql.startsWith("insert into roster_entries") || sql.startsWith("update resident_rosters") || sql.startsWith("insert into audit_logs")));
    }
}
