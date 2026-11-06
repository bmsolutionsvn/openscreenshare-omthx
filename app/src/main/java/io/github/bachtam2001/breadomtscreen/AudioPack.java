package io.github.bachtam2001.breadomtscreen;

/**
 * Playback capture hands over interleaved floats; OMT FPA1 wants one channel after another. Also
 * the two pure numbers the service needs: the meter level and the frame timestamp.
 */
public final class AudioPack {

    private AudioPack() {
    }

    /** @return engine channel-major samples, `framesPerChannel` per channel. */
    public static float[] toPlanar(float[] interleaved, int framesPerChannel, int channels) {
        float[] planar = new float[framesPerChannel * channels];
        for (int ch = 0; ch < channels; ch++) {
            for (int frame = 0; frame < framesPerChannel; frame++) {
                planar[ch * framesPerChannel + frame] = interleaved[frame * channels + ch];
            }
        }
        return planar;
    }

    /** Peak absolute value, clamped to 0..1. */
    public static float level(float[] samples, int count) {
        float peak = 0f;
        for (int i = 0; i < count && i < samples.length; i++) {
            peak = Math.max(peak, Math.abs(samples[i]));
        }
        return Math.min(1f, peak);
    }

    /** @return the frame's time on the same monotonic clock as video, in nanoseconds. */
    public static long ptsNs(long firstFrameNs, long framesSoFar, int sampleRate) {
        return firstFrameNs + framesSoFar * 1_000_000_000L / sampleRate;
    }

    /**
     * When sample 0 was captured, from an AudioTimestamp: it times sample `framePosition`, not
     * sample 0, so stamping with its nanoTime alone stamps every block late by that many samples.
     */
    public static long frameZeroNs(long timestampNs, long framePosition, int sampleRate) {
        return timestampNs - framePosition * 1_000_000_000L / sampleRate;
    }

    /**
     * The sample-0 time to stamp with: the measured one once it is more than `toleranceNs` from the
     * current one (the start was misjudged, or the audio clock drifted), else the current one, so
     * the timestamp jitter of each measurement never reaches the stream.
     */
    public static long anchor(long currentNs, long measuredNs, long toleranceNs) {
        return Math.abs(measuredNs - currentNs) > toleranceNs ? measuredNs : currentNs;
    }

    // ===== The speaker probe: a short quiet 18 kHz chirp the phone plays and then finds in its capture =====

    public static final int PROBE_HZ = 18_000;
    public static final int PROBE_SAMPLES = 1920;       // 40 ms at 48 kHz
    static final float PROBE_LEVEL = 0.05f;              // -26 dBFS
    private static final int WINDOW = 240;               // 5 ms; 18 kHz is exactly bin 90 at 48 kHz
    private static final double FOUND = PROBE_LEVEL * WINDOW / 2 * 0.3;  // 30% of the chirp's bin magnitude

    /** Sample k of the chirp at 48 kHz, with 5 ms raised-cosine edges so it starts and stops without a click. */
    public static float probeSample(int k) {
        if (k < 0 || k >= PROBE_SAMPLES) return 0f;
        final int edge = WINDOW;
        double gain = 1;
        if (k < edge) gain = 0.5 - 0.5 * Math.cos(Math.PI * k / edge);
        else if (k >= PROBE_SAMPLES - edge) gain = 0.5 - 0.5 * Math.cos(Math.PI * (PROBE_SAMPLES - 1 - k) / edge);
        return (float) (PROBE_LEVEL * gain * Math.sin(2 * Math.PI * PROBE_HZ * k / 48_000.0));
    }

    /**
     * Where the chirp starts in one channel of captured 48 kHz sound: the first sample of the first
     * 5 ms window whose 18 kHz content is chirp-loud, or -1. Music and speech carry almost nothing up
     * there, so a quiet chirp still stands out.
     */
    public static int probeOnset(float[] samples, int count) {
        final double coeff = 2 * Math.cos(2 * Math.PI * PROBE_HZ / 48_000.0);
        for (int start = 0; start + WINDOW <= count; start += WINDOW / 2) {
            double s1 = 0, s2 = 0;
            for (int i = start; i < start + WINDOW; i++) {
                final double s0 = samples[i] + coeff * s1 - s2;
                s2 = s1;
                s1 = s0;
            }
            final double magnitude = Math.sqrt(s1 * s1 + s2 * s2 - coeff * s1 * s2);
            if (magnitude >= FOUND) return start;
        }
        return -1;
    }
}