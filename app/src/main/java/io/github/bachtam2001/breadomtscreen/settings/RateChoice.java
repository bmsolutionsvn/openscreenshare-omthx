package io.github.bachtam2001.breadomtscreen.settings;

import java.util.function.IntPredicate;

/**
 * Which rates the phone can really do. A rate is offered only when the display can show it and the
 * codec can encode the chosen size at it, so a 120 Hz button can never appear on a 60 Hz phone.
 */
public final class RateChoice {

    public static final int[] RATES = {30, 60, 90, 120};

    private RateChoice() {
    }

    /**
     * @param displayMaxHz the highest refresh rate the panel reports
     * @param encoderCan   whether the codec reaches this rate at the chosen size
     * @return the offered rates, always at least {30}
     */
    public static int[] available(float displayMaxHz, IntPredicate encoderCan) {
        final int maxHz = Math.round(displayMaxHz);
        int count = 0;
        for (int rate : RATES) {
            if (rate <= maxHz && encoderCan.test(rate)) count++;
        }
        if (count == 0) return new int[]{30};

        int[] out = new int[count];
        int at = 0;
        for (int rate : RATES) {
            if (rate <= maxHz && encoderCan.test(rate)) out[at++] = rate;
        }
        return out;
    }

    /** The highest available rate at or below {@code saved}, else the lowest available. */
    public static int fallback(int saved, int[] available) {
        if (available == null || available.length == 0) return 30;
        int best = -1;
        int lowest = Integer.MAX_VALUE;
        for (int rate : available) {
            if (rate <= saved && rate > best) best = rate;
            if (rate < lowest) lowest = rate;
        }
        return best > 0 ? best : lowest;
    }
}