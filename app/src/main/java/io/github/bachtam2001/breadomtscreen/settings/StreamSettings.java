package io.github.bachtam2001.breadomtscreen.settings;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Everything OMT Screen remembers about a stream, as one object. Android-free so the defaults, the
 * allowed values and the JSON tolerance are unit-tested on the JVM; the service and the screen
 * decide what a field means.
 */
public final class StreamSettings {

    private static final int[] CAPS = {0, 1440, 1080, 720};
    private static final int[] RATES = {30, 60, 90, 120};
    private static final int[] QUALITIES = {1, 50, 100};
    private static final float[] KEYFRAMES = {0.5f, 1f, 2f};
    private static final String[] CODECS = {"auto", "hevc", "h264"};

    public String name;
    /** 0 = Native, else the short side in pixels. */
    public int shortSideCap;
    public int fps;
    /** The existing OMT quality preference: 1 = Low, 50 = Medium, 100 = High. */
    public int quality;
    /** "auto", "hevc" or "h264". */
    public String codec;
    public float keyframeSeconds;
    public boolean soundOn;
    /** true = USAGE_GAME only; false = game, media and unknown, as before. */
    public boolean gameOnly;
    public boolean keepScreenOn;

    private StreamSettings(String name) {
        this.name = name;
        this.shortSideCap = 0;
        this.fps = 60;
        this.quality = 50;
        this.codec = "auto";
        this.keyframeSeconds = 1f;
        this.soundOn = true;
        this.gameOnly = false;
        this.keepScreenOn = true;
    }

    public static StreamSettings defaults(String name) {
        return new StreamSettings(name);
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("shortSideCap", shortSideCap);
            o.put("fps", fps);
            o.put("quality", quality);
            o.put("codec", codec);
            // A float keeps "0.5" a float; the keyframe values are exactly representable.
            o.put("keyframeSeconds", (double) keyframeSeconds);
            o.put("soundOn", soundOn);
            o.put("gameOnly", gameOnly);
            o.put("keepScreenOn", keepScreenOn);
        } catch (JSONException e) {
            // org.json never throws for these keys; a value that cannot be written is a bug, and
            // the caller keeps the previous settings rather than half of the new ones.
            throw new IllegalStateException(e);
        }
        return o;
    }

    /** A missing or invalid field takes its default; unknown keys are ignored. */
    public static StreamSettings fromJson(JSONObject o, String defaultName) {
        StreamSettings s = defaults(defaultName);
        if (o == null) return s;

        String name = o.optString("name", "");
        if (!name.isEmpty()) s.name = name;

        s.shortSideCap = pick(o.optInt("shortSideCap", 0), CAPS, 0);
        s.fps = pick(o.optInt("fps", 60), RATES, 60);
        s.quality = pick(o.optInt("quality", 50), QUALITIES, 50);
        s.codec = pick(o.optString("codec", "auto"), CODECS, "auto");
        s.keyframeSeconds = pick((float) o.optDouble("keyframeSeconds", 1.0), KEYFRAMES, 1f);
        s.soundOn = o.optBoolean("soundOn", true);
        s.gameOnly = o.optBoolean("gameOnly", false);
        s.keepScreenOn = o.optBoolean("keepScreenOn", true);
        return s;
    }

    private static int pick(int value, int[] allowed, int fallback) {
        for (int a : allowed) if (a == value) return value;
        return fallback;
    }

    private static float pick(float value, float[] allowed, float fallback) {
        for (float a : allowed) if (Math.abs(a - value) < 1e-6f) return a;
        return fallback;
    }

    private static String pick(String value, String[] allowed, String fallback) {
        for (String a : allowed) if (a.equals(value)) return value;
        return fallback;
    }
}