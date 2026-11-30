// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.staffmode.common;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SessionDurationTest {
    @Test
    void computesAMonotonicDeadlineEvenAcrossCounterWrap() {
        long start = Long.MAX_VALUE - 10;
        assertEquals(1_000_000_000L, new SessionDuration(1).deadline(start) - start);
        assertThrows(IllegalArgumentException.class, () -> new SessionDuration(0));
        assertThrows(IllegalArgumentException.class, () -> new SessionDuration(3601));
    }
}
