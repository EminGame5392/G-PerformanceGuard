// Copyright (c) 2026 gortex — https://gortex.xyz — https://gortex.xyz/gmcplugins
// SPDX-License-Identifier: GPL-3.0-only
// gortex | https://g-world.fun

package xyz.gortex.gmcplugins.performanceguard.common;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TickWindowTest {
    @Test
    void throttleEntersAtTheUpperThresholdAndReleasesAtTheLowerThreshold() {
        ThrottlePolicy policy = new ThrottlePolicy(75, 55);
        policy.sample(70, 20);
        assertFalse(policy.active());
        policy.sample(75, 20);
        assertTrue(policy.active());
        policy.sample(60, 20);
        assertTrue(policy.active());
        policy.sample(55, 20);
        assertFalse(policy.active());
        policy.sample(80, 20);
        policy.sample(Double.NaN, 20);
        assertFalse(policy.active());
        assertThrows(IllegalArgumentException.class, () -> new ThrottlePolicy(60, 60));
    }

    @Test
    void neverEnablesOrKeepsRestrictionWithoutPaperTickTime() {
        ThrottlePolicy policy = new ThrottlePolicy(75, 55);
        policy.sample(90, Double.NaN);
        assertFalse(policy.active());
        policy.sample(90, 54);
        assertTrue(policy.active());
        policy.sample(90, 0);
        assertFalse(policy.active());
    }

    @Test
    void excludesInvalidSamplesAndReplacesOldestInterval() {
        TickWindow window = new TickWindow(2);
        window.record(0);
        assertFalse(window.millisecondsPerTickInterval().isPresent());
        window.record(20_000_000);
        window.record(50_000_000);
        assertEquals(35, window.millisecondsPerTickInterval().getAsDouble(), 0.001);
        window.record(100_000_000);
        assertEquals(75, window.millisecondsPerTickInterval().getAsDouble(), 0.001);
    }
}
