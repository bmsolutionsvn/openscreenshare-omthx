package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Only the rates this phone can really do, and the fallback for a rate it cannot. */
public class RateChoiceTest {

    @Test
    public void keepsRatesTheDisplayAndEncoderReach() {
        assertArrayEquals(new int[]{30, 60}, RateChoice.available(60.0f, r -> true));
        assertArrayEquals(new int[]{30, 60, 90}, RateChoice.available(120.0f, r -> r <= 90));
        assertArrayEquals(new int[]{30, 60}, RateChoice.available(59.94f, r -> true));
        assertArrayEquals(new int[]{30}, RateChoice.available(60f, r -> false));
    }

    @Test
    public void fallsBackToTheNextLowerAvailableRate() {
        assertEquals(60, RateChoice.fallback(120, new int[]{30, 60}));
        assertEquals(30, RateChoice.fallback(45, new int[]{30, 60}));
        assertEquals(60, RateChoice.fallback(30, new int[]{60}));
    }
}