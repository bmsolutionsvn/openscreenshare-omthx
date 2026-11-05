package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

/** Every setting's JSON round-trip, and what a bad or old value turns into. */
public class StreamSettingsTest {

    @Test
    public void roundTripsEveryField() {
        StreamSettings s = StreamSettings.defaults("Cam");
        s.shortSideCap = 720;
        s.fps = 30;
        s.quality = 100;
        s.codec = "h264";
        s.keyframeSeconds = 0.5f;
        s.soundOn = false;
        s.gameOnly = true;
        s.keepScreenOn = false;

        StreamSettings parsed = StreamSettings.fromJson(s.toJson(), "X");
        assertEquals(s.name, parsed.name);
        assertEquals(s.shortSideCap, parsed.shortSideCap);
        assertEquals(s.fps, parsed.fps);
        assertEquals(s.quality, parsed.quality);
        assertEquals(s.codec, parsed.codec);
        assertEquals(s.keyframeSeconds, parsed.keyframeSeconds, 0f);
        assertEquals(s.soundOn, parsed.soundOn);
        assertEquals(s.gameOnly, parsed.gameOnly);
        assertEquals(s.keepScreenOn, parsed.keepScreenOn);
    }

    @Test
    public void badValuesTakeTheirDefaultsAndUnknownKeysAreIgnored() throws Exception {
        StreamSettings parsed = StreamSettings.fromJson(
                new JSONObject("{\"fps\":45,\"codec\":\"vp9\",\"extra\":1}"), "X");
        assertEquals(60, parsed.fps);
        assertEquals("auto", parsed.codec);
        assertEquals("X", parsed.name);
        assertTrue(parsed.soundOn);
        assertFalse(parsed.gameOnly);
        assertTrue(parsed.keepScreenOn);
        assertEquals(0, parsed.shortSideCap);
        assertEquals(50, parsed.quality);
        assertEquals(1.0f, parsed.keyframeSeconds, 0f);
    }
}