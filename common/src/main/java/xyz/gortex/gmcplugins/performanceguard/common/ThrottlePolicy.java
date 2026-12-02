// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.performanceguard.common;

public final class ThrottlePolicy {
    private final double enter;
    private final double leave;
    private boolean active;

    public ThrottlePolicy(double enter, double leave) {
        if (!Double.isFinite(enter) || !Double.isFinite(leave) || leave < 50 || enter <= leave) {
            throw new IllegalArgumentException("Пороги должны удовлетворять 50 <= release-ms < enter-ms.");
        }
        this.enter = enter;
        this.leave = leave;
    }

    public void sample(double interval, double averageTickTime) {
        sample(Double.isFinite(averageTickTime) && averageTickTime > 0 ? interval : Double.NaN);
    }

    public void sample(double interval) {
        if (!Double.isFinite(interval) || interval <= 0) {
            active = false;
        } else if (active) {
            active = interval > leave;
        } else {
            active = interval >= enter;
        }
    }

    public boolean active() {
        return active;
    }
}
