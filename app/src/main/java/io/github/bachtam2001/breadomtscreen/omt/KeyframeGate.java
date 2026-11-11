package io.github.bachtam2001.breadomtscreen.omt;

/**
 * Lets a forced keyframe through at most once per {@link #MIN_GAP_MS}.
 *
 * A receiver that loses a frame asks again at once, so several receivers losing frames together
 * would otherwise make a run of IDRs and spend the bitrate on them. A request inside the gap is
 * kept, not lost: it is served when the gap ends.
 *
 * No Android import: the encoder's drain thread is the only caller, so this needs no lock.
 */
public final class KeyframeGate {
    public static final long MIN_GAP_MS = 200;

    private boolean requested;
    private boolean forced;
    private long lastForcedMs;

    /** A receiver asked for a keyframe. */
    public void request() {
        requested = true;
    }

    /** True when the encoder should be asked now; the waiting request is then served. */
    public boolean take(long nowMs) {
        if (!requested) {
            return false;
        }
        if (forced && nowMs - lastForcedMs < MIN_GAP_MS) {
            return false;
        }
        requested = false;
        forced = true;
        lastForcedMs = nowMs;
        return true;
    }
}
