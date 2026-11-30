// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.staffmode.common;

import java.util.concurrent.TimeUnit;

public final class SessionDuration {
    private final long nanos;

    public SessionDuration(int seconds) {
        if (seconds < 1 || seconds > 3600) {
            throw new IllegalArgumentException("Длительность сессии должна быть от 1 до 3600 секунд.");
        }
        nanos = TimeUnit.SECONDS.toNanos(seconds);
    }

    public long deadline(long now) {
        return now + nanos;
    }
}
