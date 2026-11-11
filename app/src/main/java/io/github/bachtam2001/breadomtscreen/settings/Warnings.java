package io.github.bachtam2001.breadomtscreen.settings;

/** The one banner the screen and the notification show when the phone needs attention. */
public final class Warnings {

    /** The value of {@code PowerManager.THERMAL_STATUS_SEVERE}, kept here so the rule is JVM-testable. */
    public static final int THERMAL_SEVERE = 3;

    public static final String HOT = "Phone is hot: lower the FPS or resolution.";
    public static final String BATTERY_LOW = "Battery low: plug in the charger.";

    private Warnings() {
    }

    /**
     * @param thermalStatus  {@code PowerManager.getCurrentThermalStatus()}
     * @param batteryPercent the sticky battery level, or negative when unknown
     * @return the copy to show, or null when the phone is fine
     */
    public static String pick(int thermalStatus, int batteryPercent, boolean charging) {
        if (thermalStatus >= THERMAL_SEVERE) return HOT;
        if (batteryPercent >= 0 && batteryPercent <= 20 && !charging) return BATTERY_LOW;
        return null;
    }
}