package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** The two warning rules, and the one that must stay silent. */
public class WarningsTest {

    private static final String HOT = "Phone is hot: lower the FPS or resolution.";
    private static final String LOW = "Battery low: plug in the charger.";

    @Test
    public void severeHeatWarns() {
        assertEquals(HOT, Warnings.pick(3, 90, false));
        assertEquals(HOT, Warnings.pick(4, 10, false));
    }

    @Test
    public void lowBatteryWarnsOnlyWhenNotCharging() {
        assertEquals(LOW, Warnings.pick(2, 20, false));
        assertNull(Warnings.pick(2, 20, true));
    }

    @Test
    public void anUnknownBatteryPercentNeverWarns() {
        assertNull(Warnings.pick(0, -1, false));
    }
}