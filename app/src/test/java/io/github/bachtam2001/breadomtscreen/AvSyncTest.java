package io.github.bachtam2001.breadomtscreen;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** Picture and sound leave together: the picture waits as long as the sound, sends keep order. */
public class AvSyncTest {

    private static final long MS = 1_000_000L;

    @Test
    public void withoutSoundThePictureGoesAtOnce() {
        AvSync sync = new AvSync();
        assertEquals(500 * MS, sync.videoDueNs(480 * MS, 500 * MS));
    }

    @Test
    public void thePictureWaitsAsLongAsTheSound() {
        AvSync sync = new AvSync();
        sync.audioSent(1_080 * MS, 1_000 * MS);  // the sound left 80 ms after its time
        assertEquals(2_080 * MS, sync.videoDueNs(2_000 * MS, 1_090 * MS));
    }

    @Test
    public void soundHeldToItsTimeHoldsNoPicture() {
        AvSync sync = new AvSync();
        sync.audioSent(1_000 * MS, 1_000 * MS);  // sent right at its stamp
        assertEquals(2_000 * MS, sync.videoDueNs(2_000 * MS, 1_010 * MS));
    }

    @Test
    public void oneLateBlockMovesTheDelayOnlyALittle() {
        AvSync sync = new AvSync();
        sync.audioSent(1_080 * MS, 1_000 * MS);
        sync.audioSent(1_196 * MS, 1_100 * MS);  // 96 ms: a sixteenth of the extra 16 ms
        assertEquals(2_081 * MS, sync.videoDueNs(2_000 * MS, 1_200 * MS));
    }

    @Test
    public void theDelayIsCappedAndStopsWhenTheSoundDoes() {
        AvSync sync = new AvSync();
        sync.audioSent(10_000 * MS, 1_000 * MS);  // nine seconds behind: capped
        assertEquals(2_000 * MS + AvSync.MAX_LAG_NS, sync.videoDueNs(2_000 * MS, 10_100 * MS));
        assertEquals(12_000 * MS, sync.videoDueNs(11_000 * MS, 12_000 * MS));  // two seconds of no sound
    }

    @Test
    public void theSpeakerDelayIsWhatTheMixerTookMinusWhatIsPlaying() {
        // The speaker played frame 48 000 at 10 s; 10 ms later the mixer has taken 51 360 frames:
        // 48 480 are playing, so 2 880 frames (60 ms) are on their way to the speaker.
        assertEquals(60 * MS, AudioPack.outputLatencyNs(51_360, 48_000, 10_000 * MS, 10_010 * MS, 48_000), 1);
    }

    @Test
    public void heldSendsLeaveInOrderAndNotBeforeTheirTime() throws Exception {
        final List<Integer> sent = new ArrayList<>();
        final List<Long> sentAt = new ArrayList<>();
        TimedQueue queue = new TimedQueue("test");
        final long t0 = System.nanoTime();
        for (int i = 0; i < 3; i++) {
            final int id = i;
            assertFalse(queue.sendNowIfFree(t0 + 40 * MS, System.nanoTime(), () -> sent.add(-1)));
            queue.push(t0 + 40 * MS, () -> {
                synchronized (sent) {
                    sent.add(id);
                    sentAt.add(System.nanoTime());
                    sent.notifyAll();
                }
            });
        }
        // Due now, but three are held ahead of it: it must wait its turn.
        assertFalse(queue.sendNowIfFree(t0, System.nanoTime(), () -> sent.add(-1)));
        queue.push(t0, () -> {
            synchronized (sent) {
                sent.add(3);
                sent.notifyAll();
            }
        });
        synchronized (sent) {
            final long end = System.currentTimeMillis() + 2_000;
            while (sent.size() < 4 && System.currentTimeMillis() < end) sent.wait(100);
        }
        // Nothing held and due: sent straight away, on this thread.
        assertTrue(queue.sendNowIfFree(t0, System.nanoTime(), () -> sent.add(4)));
        queue.stop();
        assertEquals(Arrays.asList(0, 1, 2, 3, 4), sent);
        assertTrue(sentAt.get(0) - t0 >= 40 * MS);
    }
}
