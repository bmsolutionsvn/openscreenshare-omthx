package io.github.bachtam2001.breadomtscreen.settings;

/**
 * The size cap: the short side is what a portrait phone and a landscape phone share, so capping it
 * keeps the phone's shape in both orientations and never depends on which way round the screen is.
 */
public final class SizeCap {

    private SizeCap() {
    }

    /**
     * @param shortSideCap 0 = Native (no cap); otherwise the short side in pixels
     * @return {width, height} with even sides, never larger than the request
     */
    public static int[] cap(int width, int height, int shortSideCap) {
        int w = width & ~1;
        int h = height & ~1;
        if (w < 2 || h < 2) return new int[]{w, h};

        final int shortSide = Math.min(w, h);
        if (shortSideCap <= 0 || shortSide <= shortSideCap) {
            return new int[]{w, h};   // never upscale
        }

        final int longSide = Math.max(w, h);
        int capped = (int) ((long) longSide * shortSideCap / shortSide) & ~1;
        if (capped < 2) capped = 2;
        return w <= h
                ? new int[]{shortSideCap & ~1, capped}
                : new int[]{capped, shortSideCap & ~1};
    }
}