// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.performanceguard.common;

import java.util.OptionalDouble;

public final class TickWindow {
    private final long[] samples;
    private int next;
    private int size;
    private long sum;

    public TickWindow(int capacity) {
        if (capacity < 1 || capacity > 1200) {
            throw new IllegalArgumentException("Окно должно содержать от 1 до 1200 тиков.");
        }
        samples = new long[capacity];
    }

    public void record(long nanos) {
        if (nanos <= 0) {
            return;
        }
        sum -= samples[next];
        samples[next] = Math.min(nanos, 60_000_000_000L);
        sum += samples[next];
        next = (next + 1) % samples.length;
        size = Math.min(size + 1, samples.length);
    }

    public OptionalDouble millisecondsPerTickInterval() {
        return size == 0 ? OptionalDouble.empty() : OptionalDouble.of(sum / (size * 1_000_000.0));
    }
}
