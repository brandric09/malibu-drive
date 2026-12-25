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
}
