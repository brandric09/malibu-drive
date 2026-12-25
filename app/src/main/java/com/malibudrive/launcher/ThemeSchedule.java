package com.malibudrive.launcher;

/** Pure, testable local-clock theme logic. Times are minutes since midnight. */
public final class ThemeSchedule {
    private ThemeSchedule() {}

    public static boolean isDay(int now, int dayStart, int nightStart) {
        if (now < 0 || now >= 1440 || dayStart < 0 || dayStart >= 1440
                || nightStart < 0 || nightStart >= 1440) {
            throw new IllegalArgumentException("time outside one day");
        }
        // Equal times are ambiguous. Prefer day for visibility and explain in UI.
        if (dayStart == nightStart) return true;
        if (dayStart < nightStart) return now >= dayStart && now < nightStart;
        return now >= dayStart || now < nightStart;
    }

    /** Sunrise and sunset in local minutes since midnight (NOAA approximation). East longitude is positive. */
    public static int[] sun(int dayOfYear, double latitude, double longitude, int utcOffsetMinutes) {
        double g = 2 * Math.PI / 365 * (dayOfYear - 1);
        double equation = 229.18 * (0.000075 + 0.001868 * Math.cos(g) - 0.032077 * Math.sin(g)
                - 0.014615 * Math.cos(2 * g) - 0.040849 * Math.sin(2 * g));
        double tilt = 0.006918 - 0.399912 * Math.cos(g) + 0.070257 * Math.sin(g) - 0.006758 * Math.cos(2 * g)
                + 0.000907 * Math.sin(2 * g) - 0.002697 * Math.cos(3 * g) + 0.00148 * Math.sin(3 * g);
        double lat = Math.toRadians(latitude);
        double cos = Math.cos(Math.toRadians(90.833)) / (Math.cos(lat) * Math.cos(tilt)) - Math.tan(lat) * Math.tan(tilt);
        double half = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
        return new int[] {
                Math.floorMod((int) Math.round(720 - 4 * (longitude + half) - equation + utcOffsetMinutes), 1440),
                Math.floorMod((int) Math.round(720 - 4 * (longitude - half) - equation + utcOffsetMinutes), 1440)};
    }
}
