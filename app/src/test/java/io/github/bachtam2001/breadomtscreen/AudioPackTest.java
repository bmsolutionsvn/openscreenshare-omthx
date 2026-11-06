package io.github.bachtam2001.breadomtscreen;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Interleaved playback-capture samples to OMT FPA1 planar audio, the meter, and timestamps. */
public class AudioPackTest {

    @Test
    public void interleavedBecomesPlanarByChannel() {
        assertArrayEquals(new float[]{1, 3, 5, 2, 4, 6},
                AudioPack.toPlanar(new float[]{1, 2, 3, 4, 5, 6}, 3, 2), 0f);
    }

    @Test
    public void meterIsTheClampedPeak() {
        assertEquals(0f, AudioPack.level(new float[]{0f, 0f}, 2), 0f);
        assertEquals(0.5f, AudioPack.level(new float[]{0.25f, -0.5f}, 2), 0f);
        assertEquals(1f, AudioPack.level(new float[]{2f}, 1), 0f);
    }

    @Test
    public void timestampsAdvanceOnTheMonotonicClock() {
        assertEquals(1_000_001_000L, AudioPack.ptsNs(1_000, 48_000, 48_000));
    }

    @Test
    public void sampleZeroIsTimedBackFromTheReportedPosition() {
        // The capture reports sample 4800 at 5 s: sample 0 was captured 100 ms earlier.
        assertEquals(4_900_000_000L, AudioPack.frameZeroNs(5_000_000_000L, 4_800, 48_000));
    }

    @Test
    public void theClockIsReAnchoredOnlyWhenItHasDrifted() {
        final long tol = 10_000_000L;
        assertEquals(1_000L, AudioPack.anchor(1_000L, 1_000L + 9_000_000L, tol));    // jitter: keep
        assertEquals(1_000L + 11_000_000L, AudioPack.anchor(1_000L, 1_000L + 11_000_000L, tol));
        assertEquals(1_000L - 11_000_000L, AudioPack.anchor(1_000L, 1_000L - 11_000_000L, tol));
    }
}