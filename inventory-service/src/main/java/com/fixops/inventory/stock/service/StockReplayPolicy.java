package com.fixops.inventory.stock.service;

import com.fixops.inventory.common.exception.auth.OrgAccessDeniedException;

/** A replay is available only to the original, currently authorized actor. */
final class StockReplayPolicy {
    private StockReplayPolicy() {}
    static void requireActor(Long recordedActor, long currentActor) {
        if (currentActor <= 0 || recordedActor == null || recordedActor.longValue() != currentActor) {
            throw new OrgAccessDeniedException();
        }
    }
}
