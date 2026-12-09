package com.fixops.inventory.request.service;

import com.fixops.inventory.request.dto.PartRequestResult;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PartRequestApprovalPolicyTest {
    private PartRequestResult request(String type, Long partId, int quantity) {
        return new PartRequestResult(1L, type, partId, "part", "sku", null, null, null, quantity,
                null, null, "REQUESTED", null, 5L, null, null, null, null, null, java.util.List.of());
    }
    @Test void changesRequireAdditionalPermission() {
        assertTrue(PartRequestService.requiresPartChange(request("REACTIVATE", 2L, 1)));
        assertTrue(PartRequestService.requiresPartChange(request("STOCK", 2L, 0)));
    }
    @Test void ordinaryApprovalsDoNotChangeParts() {
        assertFalse(PartRequestService.requiresPartChange(request("STOCK", 2L, 5)));
        assertFalse(PartRequestService.requiresPartChange(request("STOCK", null, 5)));
    }
}
