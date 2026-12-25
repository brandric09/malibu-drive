package com.malibudrive.launcher;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** Conservative parser for headerless CAN mode 03 responses, including the numbered parts
 * ("00A", "0: ...", "1: ...") used for three or more codes. Unknown or out-of-order responses are deliberately NOT interpreted as no faults. */
public final class ObdCodes {
    public static final class Result {
        public final boolean understood;
        public final List<String> codes;
        Result(boolean understood, List<String> codes) {
            this.understood = understood; this.codes = codes;
        }
    }

    private ObdCodes() {}

    public static Result parseCanMode03(String input) {
        if (input == null) return new Result(false, new ArrayList<String>());
        LinkedHashSet<String> found = new LinkedHashSet<>();
        input = joinParts(input);
        boolean gotValidReply = false;
        for (String raw : input.toUpperCase(Locale.US).replace('>', ' ').split("[\\r\\n]+")) {
            String line = raw.trim();
            if (line.isEmpty() || line.equals("03") || line.equals("OK")
                    || line.startsWith("SEARCHING") || line.startsWith("BUS INIT")) continue;
            if (line.contains(":") || line.contains("NO DATA") || line.contains("ERROR")
                    || line.contains("STOPPED") || line.contains("?")) {
                return new Result(false, new ArrayList<String>(found));
            }
            String compact = line.replace(" ", "");
            if (!compact.matches("[0-9A-F]+") || (compact.length() % 2) != 0
                    || compact.length() < 4 || !compact.startsWith("43")) {
                return new Result(false, new ArrayList<String>(found));
            }
            int count = Integer.parseInt(compact.substring(2, 4), 16);
            if (count > 20 || compact.length() < 4 + count * 4) {
                return new Result(false, new ArrayList<String>(found));
            }
            for (int i = 0; i < count; i++) {
                int a = Integer.parseInt(compact.substring(4 + i * 4, 6 + i * 4), 16);
                int b = Integer.parseInt(compact.substring(6 + i * 4, 8 + i * 4), 16);
                if (a == 0 && b == 0) return new Result(false, new ArrayList<String>(found));
                char family = "PCBU".charAt((a >>> 6) & 3);
                String code = String.format(Locale.US, "%c%d%X%02X", family,
                        (a >>> 4) & 3, a & 15, b);
                found.add(code);
            }
            gotValidReply = true;
        }
        return new Result(gotValidReply, new ArrayList<String>(found));
    }

    /** Rebuilds a numbered reply into one line. Anything incomplete is left alone and rejected later. */
    private static String joinParts(String input) {
        if (!input.contains(":")) return input;
        StringBuilder rest = new StringBuilder(), data = new StringBuilder();
        int length = -1, next = 0;
        for (String raw : input.toUpperCase(Locale.US).replace('>', ' ').split("[\\r\\n]+")) {
            String line = raw.trim().replace(" ", "");
            if (line.matches("0[0-9A-F]{2}") && length < 0) length = Integer.parseInt(line, 16);
            else if (line.matches("[0-9A-F]:[0-9A-F]+")) {
                if (length < 0 || Character.digit(line.charAt(0), 16) != next % 16) return input;
                next++;
                data.append(line.substring(2));
            } else rest.append(raw).append('\r');
        }
        if (length < 0 || data.length() < length * 2) return input;
        return rest + data.substring(0, length * 2);
    }

    public static String guidance(String code) {
        if (code == null) return "Look up the code and have the system checked before replacing parts.";
        if (code.equals("P0300")) return "The engine reported misfires in multiple or unspecified cylinders. Check ignition, fuel, and air as possible causes.";
        if (code.matches("P030[1-4]")) return "The engine reported a misfire in cylinder " + code.substring(4) + ". Ignition, fuel, and compression are possible places to check.";
        if (code.equals("P0420")) return "The car reported low catalyst-system efficiency. Exhaust leaks and oxygen-sensor readings are among the things to check.";
        if (code.equals("P0455") || code.equals("P0456") || code.equals("P0442")) return "The car reported a possible fuel-vapor-system leak. Check that the fuel cap is seated, then have the system tested.";
        if (code.equals("P0171")) return "The engine reported a lean fuel mixture. Air leaks, fuel delivery, and sensor readings are possible places to check.";
        if (code.equals("P0128")) return "The engine reported a coolant warm-up problem. The thermostat and coolant-temperature reading are possible places to check.";
        return "Look up this code for the vehicle and have the system checked before replacing parts.";
    }
}
