package io.github.bachtam2001.breadomtscreen.omt;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * P2: several receivers losing frames at once ask for several keyframes. The encoder is asked once
 * per 200 ms instead, and a request that arrives inside the gap is served when the gap ends - a
 * request is never lost, only paced.
 */
public class KeyframeGateTest {

    @Test
    public void noRequestGivesNoKeyframe() {
        assertFalse(new KeyframeGate().take(1000));
    }

    @Test
    public void aRequestGivesOneKeyframe() {
        KeyframeGate gate = new KeyframeGate();
        gate.request();
        assertTrue(gate.take(1000));
        assertFalse(gate.take(1100));
    }

    @Test
    public void aRequestInsideTheGapIsServedWhenTheGapEnds() {
        KeyframeGate gate = new KeyframeGate();
        gate.request();
        assertTrue(gate.take(1000));
        gate.request();
        assertFalse("100 ms after the last keyframe", gate.take(1100));
        assertTrue("200 ms after the last keyframe", gate.take(1200));
    }

    @Test
    public void requestsInsideTheGapAreOneKeyframeNotSeveral() {
        KeyframeGate gate = new KeyframeGate();
        gate.request();
        assertTrue(gate.take(1000));
        for (int i = 0; i < 5; i++) {
            gate.request();
            assertFalse(gate.take(1000 + i * 10));
        }
        assertTrue(gate.take(1200));
        assertFalse("the run of requests was served by that one", gate.take(1400));
    }
}
