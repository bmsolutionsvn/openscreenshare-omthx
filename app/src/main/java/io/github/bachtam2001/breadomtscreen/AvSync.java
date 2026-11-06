package io.github.bachtam2001.breadomtscreen;

/**
 * Keeps picture and sound in step. Android hands captured sound over through its remote-submix pipe,
 * ~50-80 ms after it played (measured); the picture leaves much sooner. This tracks how far behind
 * its capture time the sound leaves, and says when a picture should leave to be just as far behind,
 * so every receiver gets the two together whether it plays by timestamp or on arrival.
 * All times are System.nanoTime(), the clock both the audio and the video timestamps use.
 */
public final class AvSync {

    /** Never hold the picture longer than this, whatever the sound does. */
    static final long MAX_LAG_NS = 250_000_000L;
    /** No sound sent for this long (sound off, capture stopped): pictures go at once. */
    static final long STALE_NS = 1_000_000_000L;

    private long lagNs = -1;
    private long lastAudioNs;

    /** A sound block whose last sample was captured at `blockEndNs` has just been sent. */
    public synchronized void audioSent(long nowNs, long blockEndNs) {
        final long sample = Math.max(0, Math.min(MAX_LAG_NS, nowNs - blockEndNs));
        // Each block's lag jitters by about a mixer period; a second's average is the delay to match.
        lagNs = lagNs < 0 ? sample : lagNs + (sample - lagNs) / 16;
        lastAudioNs = nowNs;
    }

    /** When the picture captured at `ptsNs` should be sent: at or before `nowNs` means now. */
    public synchronized long videoDueNs(long ptsNs, long nowNs) {
        if (lagNs < 0 || nowNs - lastAudioNs > STALE_NS) return nowNs;
        return ptsNs + lagNs;
    }
}
