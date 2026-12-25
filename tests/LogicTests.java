import com.malibudrive.launcher.ThemeSchedule;
import com.malibudrive.launcher.ObdCodes;
import com.malibudrive.launcher.AppMatcher;

public class LogicTests {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    public static void main(String[] args) {
        check(!ThemeSchedule.isDay(419, 420, 1140), "before day");
        check(ThemeSchedule.isDay(420, 420, 1140), "day boundary");
        check(ThemeSchedule.isDay(1139, 420, 1140), "before night");
        check(!ThemeSchedule.isDay(1140, 420, 1140), "night boundary");
        check(ThemeSchedule.isDay(30, 1320, 360), "overnight day range");
        check(!ThemeSchedule.isDay(720, 1320, 360), "overnight night range");
        ObdCodes.Result one = ObdCodes.parseCanMode03("SEARCHING...\r43 01 03 00 00 00\r>");
        check(one.understood && one.codes.size() == 1 && one.codes.get(0).equals("P0300"), "one CAN code");
        ObdCodes.Result none = ObdCodes.parseCanMode03("43 00 00 00 00\r>");
        check(none.understood && none.codes.isEmpty(), "explicit empty response");
        check(!ObdCodes.parseCanMode03("NO DATA\r>").understood, "no data is not a clean bill of health");
        check(!ObdCodes.parseCanMode03("0: 43 02 03 00\r1: 04 20").understood, "unsupported multi frame");
        check(!ObdCodes.parseCanMode03("43 02 03 00").understood, "truncated response");
        check(ObdCodes.parseCanMode03("43 01 03 01\r43 01 03 02").codes.size() == 2, "multiple modules");
        java.util.List<String> four = ObdCodes.parseCanMode03("SEARCHING...\r00A\r0: 43 04 01 03 01 04\r1: 04 20 04 55 AA AA AA\r\r").codes;
        check(four.equals(java.util.Arrays.asList("P0103", "P0104", "P0420", "P0455")), "four codes in parts: " + four);
        check(!ObdCodes.parseCanMode03("00A\r0: 43 04 01 03 01 04").understood, "missing part");
        check(!ObdCodes.parseCanMode03("00A\r0: 43 04 01 03 01 04\r2: 04 20 04 55 AA AA AA").understood, "part out of order");
        check(ObdCodes.guidance("P0302").contains("cylinder 2"), "guidance");
        if (AppMatcher.pick("android_auto", java.util.Arrays.asList("Open Headunit", "ZLink")) != 0)
            throw new AssertionError("Open Headunit should win for Car Connect");
        if (AppMatcher.pick("carplay", java.util.Arrays.asList("Open Headunit", "ZLink")) != 1)
            throw new AssertionError("CarPlay stays on ZLink");
        if (AppMatcher.pick("android_auto", java.util.Arrays.asList("ZLink")) != -1)
            throw new AssertionError("Android button never opens ZLink");
        int[] winter = ThemeSchedule.sun(359, 37, -95, -360);
        if (winter[0] < 440 || winter[0] > 470 || winter[1] < 1015 || winter[1] > 1045)
            throw new AssertionError("Christmas sun times: " + winter[0] + " " + winter[1]);
        java.util.List<String> apps = java.util.Arrays.asList("Camera", "Radio", "Spotify", "Phone", "ZLink", "Maps Go");
        check(AppMatcher.pick("music", apps) == 2, "preferred music app");
        check(AppMatcher.pick("phone", apps) == 3, "phone app");
        check(AppMatcher.pick("carplay", apps) == 4, "phone link");
        check(AppMatcher.pick("navigation", apps) == -1, "no guess on partial name");
        check(AppMatcher.pick("unknown", apps) == -1, "unknown key");
        System.out.println("PASS: theme boundaries, CAN code parsing, and failure cases");
    }
}
