package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The live card's numbers as the crew reads them. */
public class StatsFormatTest {

    @Test
    public void framesPerSecondHasOneDecimal() {
        assertEquals("59.8 fps", StatsFormat.fps(59.84));
    }

    @Test
    public void megabitsHasOneDecimal() {
        assertEquals("20.1 Mbps", StatsFormat.mbps(2_512_500));
    }

    @Test
    public void batteryShowsChargeAndWholeDegrees() {
        assertEquals("64% · charging · 38 °C", StatsFormat.battery(64, true, 37.6f));
        assertEquals("64% · 37 °C", StatsFormat.battery(64, false, 37.4f));
    }

    @Test
    public void anUnreportedTemperatureIsLeftOut() {
        assertEquals("64% · charging", StatsFormat.battery(64, true, Float.NaN));
        assertEquals("64%", StatsFormat.battery(64, false, Float.NaN));
    }

    @Test
    public void theEstimateIsAWholeNumberOfMegabits() {
        assertEquals("~16 Mbps", StatsFormat.mbpsEstimate(15_500_000));
    }
}