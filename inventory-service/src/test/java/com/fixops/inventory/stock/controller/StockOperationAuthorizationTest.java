package com.fixops.inventory.stock.controller;

import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;
import com.fixops.inventory.common.security.CurrentMember;
import com.fixops.inventory.common.security.InventoryAuthorization;
import com.fixops.inventory.stock.service.CompensationService;
import com.fixops.inventory.stock.service.StockService;
import com.fixops.inventory.stock.service.StockQueryService;
import org.junit.jupiter.api.Test;
import static com.fixops.inventory.common.security.InventoryAuthorization.Operation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockOperationAuthorizationTest {
    private final InventoryAuthorization auth = mock(InventoryAuthorization.class);
    private final StockService stock = mock(StockService.class);
    private final CompensationService compensation = mock(CompensationService.class);
    private final StockQueryService query = mock(StockQueryService.class);
    private final StockController writes = new StockController(stock, compensation, auth);
    private final StockQueryController reads = new StockQueryController(query, auth);
    private final String bearer = "Bearer test";

    @Test void writeDenialPrecedesBusinessLogic() {
        when(auth.requireOperation(bearer, 20L, 30L, STOCK_WRITE)).thenThrow(new OrgAccessDeniedException());
        assertThrows(OrgAccessDeniedException.class, () -> writes.receive(bearer, 20L, 30L, "key", null));
        assertThrows(OrgAccessDeniedException.class, () -> writes.adjust(bearer, 20L, 30L, "key", null));
        verify(auth, times(2)).requireOperation(bearer, 20L, 30L, STOCK_WRITE);
        verifyNoInteractions(stock, compensation);
    }

    @Test void usageDenialPrecedesBusinessLogic() {
        when(auth.requireOperation(bearer, 20L, 30L, STOCK_USAGE)).thenThrow(new OrgAccessDeniedException());
        assertThrows(OrgAccessDeniedException.class, () -> writes.use(bearer, 20L, 30L, "key", null));
        assertThrows(OrgAccessDeniedException.class, () -> writes.useBatch(bearer, 20L, 30L, "key", null));
        assertThrows(OrgAccessDeniedException.class, () -> writes.returnUsage(bearer, 20L, 30L, "key", null));
        verify(auth, times(3)).requireOperation(bearer, 20L, 30L, STOCK_USAGE);
        verifyNoInteractions(stock, compensation);
    }

    @Test void readDenialPrecedesQueries() {
        when(auth.requireOperation(bearer, 20L, 30L, STOCK_READ)).thenThrow(new OrgAccessDeniedException());
        assertThrows(OrgAccessDeniedException.class, () -> reads.movements(bearer, 20L, 30L, 1L, null, null, null, null, 0, 20));
        assertThrows(OrgAccessDeniedException.class, () -> reads.usages(bearer, 20L, 30L, null, null, 0, 20));
        verify(auth, times(2)).requireOperation(bearer, 20L, 30L, STOCK_READ);
        verifyNoInteractions(query);
    }

    @Test void technicianStillCannotReadUnfilteredMovements() {
        when(auth.requireOperation(bearer, 20L, 30L, STOCK_READ)).thenReturn(new CurrentMember(5L, "TECHNICIAN", 20L));
        assertThrows(OrgAccessDeniedException.class, () -> reads.movements(bearer, 20L, 30L, null, null, null, null, null, 0, 20));
        verifyNoInteractions(query);
    }
}
