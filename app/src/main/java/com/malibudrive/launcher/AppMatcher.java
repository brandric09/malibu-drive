package com.malibudrive.launcher;

import java.util.List;
import java.util.Locale;

/** Picks the installed app for a shortcut by name. Returns -1 when unsure,
 * so the launcher never opens a guess it cannot justify. */
public final class AppMatcher {
    private AppMatcher() {}

    public static int pick(String key, List<String> labels) {
        String[] wanted;
        switch (key) {
            case "navigation": wanted = new String[]{"google maps", "maps", "waze", "navigation"}; break;
            case "music": wanted = new String[]{"spotify", "youtube music", "music"}; break;
            case "radio": wanted = new String[]{"radio", "fm radio", "car radio", "am/fm radio", "fm"}; break;
            case "phone": wanted = new String[]{"phone", "bluetooth phone", "bt phone", "bluetooth"}; break;
            case "android_auto": wanted = new String[]{"open headunit", "headunit revived", "zlink5", "zlink", "z-link"}; break;
            case "carplay": wanted = new String[]{"zlink5", "zlink", "z-link", "carplay", "autokit", "tlink"}; break;
            case "camera": wanted = new String[]{"reverse camera", "backup camera", "camera"}; break;
            case "diagnostics": wanted = new String[]{"zus", "torque lite", "torque pro", "car scanner", "obd"}; break;
            default: return -1;
        }
        // Names are tried in order of preference; only a whole-name match counts.
        for (String name : wanted)
            for (int i = 0; i < labels.size(); i++)
                if (labels.get(i).trim().toLowerCase(Locale.US).equals(name)) return i;
        return -1;
    }
}
