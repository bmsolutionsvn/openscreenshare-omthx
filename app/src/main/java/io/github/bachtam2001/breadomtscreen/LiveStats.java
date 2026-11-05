package io.github.bachtam2001.breadomtscreen;

/**
 * What the live card shows. The service fills one in on every poll and hands it to the screen; a
 * plain data holder, so no rule lives here.
 */
public final class LiveStats {

    public double fps;
    public long bytesPerSecond;
    public long dropped;
    public long recovered;
    public String[] viewers = new String[0];
    public boolean soundOn;
    public int batteryPercent = -1;
    public boolean charging;
    public float batteryTempC = Float.NaN;   // NaN: not reported
    /** The warning copy, or null when the phone is fine. */
    public String warning;
}