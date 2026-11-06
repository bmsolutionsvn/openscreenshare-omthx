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

    /**
     * How long sound takes from the mixer to the speaker, from an AudioTrack: `mixedFrames` (its
     * playback head) is what the mixer has taken, the timestamp says which frame the speaker played
     * when. Video players show each picture when its sound reaches the speaker, so playback capture,
     * which takes the sound at the mixer, gets it this much ahead of its picture.
     */
    public static long outputLatencyNs(long mixedFrames, long timestampFrame, long timestampNs,
                                       long nowNs, int sampleRate) {
        final double playingNow = timestampFrame + (nowNs - timestampNs) * (double) sampleRate / 1e9;
        return (long) ((mixedFrames - playingNow) * 1e9 / sampleRate);
    }
}