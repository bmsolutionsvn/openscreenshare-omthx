package io.github.bachtam2001.breadomtscreen.settings;

import java.util.Locale;

/** The live card's numbers, exactly as the crew reads them. */
public final class StatsFormat {

    private StatsFormat() {
    }

    public static String fps(double fps) {
        return String.format(Locale.ROOT, "%.1f fps", fps);
    }

    public static String mbps(long bytesPerSecond) {
        return String.format(Locale.ROOT, "%.1f Mbps", bytesPerSecond * 8.0 / 1e6);
    }

    public static String battery(int percent, boolean charging, float tempC) {
        return percent + "% · " + (charging ? "charging · " : "") + Math.round(tempC) + " °C";
    }

    public static String mbpsEstimate(int bitsPerSecond) {
        return String.format(Locale.ROOT, "~%d Mbps", Math.round(bitsPerSecond / 1e6));
    }
}