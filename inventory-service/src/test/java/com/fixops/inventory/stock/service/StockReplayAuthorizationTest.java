package com.fixops.inventory.stock.service;

import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StockReplayAuthorizationTest {
    @Test void originalActorMayReplay() {
        assertDoesNotThrow(() -> StockReplayPolicy.requireActor(5L, 5L));
    }
    @Test void differentActorCannotReplay() {
        assertThrows(OrgAccessDeniedException.class, () -> StockReplayPolicy.requireActor(5L, 6L));
    }
    @Test void missingOrInvalidActorFailsClosed() {
        assertThrows(OrgAccessDeniedException.class, () -> StockReplayPolicy.requireActor(null, 5L));
        assertThrows(OrgAccessDeniedException.class, () -> StockReplayPolicy.requireActor(0L, 0L));
    }
}
