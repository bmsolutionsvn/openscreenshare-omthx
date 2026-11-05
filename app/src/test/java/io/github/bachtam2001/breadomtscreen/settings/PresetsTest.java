package io.github.bachtam2001.breadomtscreen.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

/** Named settings sets: garbage in gives none, and names keep their insertion order. */
public class PresetsTest {

    @Test
    public void garbageOrNothingParsesToNoPresets() {
        assertTrue(Presets.parse("not json", "X").names().isEmpty());
        assertTrue(Presets.parse(null, "X").names().isEmpty());
    }

    @Test
    public void namesKeepInsertionOrderAcrossAnOverwriteAndARemove() {
        Presets presets = new Presets();
        StreamSettings a = StreamSettings.defaults("A");
        StreamSettings b = StreamSettings.defaults("B");
        StreamSettings c = StreamSettings.defaults("C");
        presets.put(a.name, a);
        presets.put(b.name, b);
        presets.put(c.name, c);
        presets.put(b.name, b);   // overwrite keeps its place
        presets.remove(c.name);
        assertEquals(Arrays.asList("A", "B"), presets.names());
    }

    @Test
    public void jsonRoundTripKeepsNamesAndValues() {
        Presets presets = new Presets();
        StreamSettings a = StreamSettings.defaults("Match 1080p");
        a.shortSideCap = 1080;
        a.fps = 90;
        presets.put(a.name, a);

        Presets parsed = Presets.parse(presets.toJson(), "X");
        assertEquals(presets.names(), parsed.names());
        StreamSettings got = parsed.get(a.name);
        assertEquals(a.shortSideCap, got.shortSideCap);
        assertEquals(a.fps, got.fps);
    }
}