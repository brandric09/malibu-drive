package com.malibudrive.launcher;

import java.util.Locale;

/** Turns Open Headunit's shared Android Auto directions into short text. Pure and testable. */
final class HeadunitRoute {
    static final String PACKAGE = "com.andrerinas.headunitrevived";
    static final String NAVIGATION = PACKAGE + ".NAVIGATION_UPDATE";
    static final String SESSION = PACKAGE + ".SESSION_STATE";

    final String arrow, distance, road, trip;
    /** "42 min · 35 mi · 2:48 PM", and where to; either may be empty. */
    String summary = "", destination = "";
    int metersLeft = -1;

    private HeadunitRoute(String arrow, String distance, String road, String trip) {
        this.arrow = arrow; this.distance = distance; this.road = road; this.trip = trip;
    }

    /** Null means no route. event and side are the wire values documented by Open Headunit. */
    static HeadunitRoute of(int event, int side, String action, int meters, String road,
                            String arrival, long seconds, int totalMeters, String destination) {
        boolean noTurn = event <= 0 && meters < 0 && empty(road);
        if (noTurn && empty(arrival) && seconds < 0 && totalMeters < 0 && empty(destination)) return null;
        String turn = empty(action) || event <= 0 ? "Continue" : action;
        if ((event >= 3 && event <= 10) && side == 1) turn += " left";
        if ((event >= 3 && event <= 10) && side == 2) turn += " right";
        if (event == 1) turn = "Head";
        if (!empty(road)) turn += event == 19 ? ": " + road : road.trim().startsWith("toward") ? " " + road.trim() : " onto " + road;
        StringBuilder trip = new StringBuilder();
        if (!empty(arrival)) add(trip, "Arrive " + arrival);
        if (seconds >= 0) add(trip, time(seconds));
        if (totalMeters >= 0) add(trip, distance(totalMeters));
        if (!empty(destination)) add(trip, destination);
        HeadunitRoute route = new HeadunitRoute(arrow(event, side), meters < 0 ? "" : distance(meters), turn,
                trip.length() == 0 ? "Android Auto" : trip.toString());
        StringBuilder sum = new StringBuilder();
        if (seconds >= 0) add(sum, time(seconds));
        if (totalMeters >= 0) add(sum, distance(totalMeters));
        if (!empty(arrival)) add(sum, arrival);
        route.summary = sum.toString();
        route.destination = empty(destination) ? "" : destination.trim();
        route.metersLeft = totalMeters;
        return route;
    }

    /** The "connected" field of Open Headunit's state reply, or null when it did not answer. */
    static Boolean connected(String reply) {
        if (reply == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"connected\"\\s*:\\s*(true|false)").matcher(reply);
        return m.find() ? Boolean.valueOf(m.group(1)) : null;
    }

    /** Why a session ended, in plain words; empty while one is running. */
    static String ended(String state, String reason) {
        if (!"disconnected".equals(state) && !"failed".equals(state)) return "";
        switch (reason == null ? "" : reason) {
            case "user_exit": return "Android Auto was closed";
            case "link_lost": return "The phone's connection dropped";
            case "phone_left": return "The phone ended Android Auto";
            case "handshake_failed": return "The phone refused the connection";
            case "peer_silent": return "The phone stopped answering";
            case "connect_failed": return "The phone could not be reached";
            default: return "Android Auto stopped";
        }
    }

    private static String arrow(int event, int side) {
        boolean left = side == 1, right = side == 2;
        if (event == 19) return "◉";
        if (event == 6) return left ? "↶" : right ? "↷" : "↻";
        if (event >= 11 && event <= 13) return "↻";
        if (event == 3 || event == 7 || event == 8 || event == 9 || event == 10) return left ? "↖" : right ? "↗" : "↑";
        if (event == 4 || event == 5) return left ? "←" : right ? "→" : "↑";
        return "↑";
    }

    static String distance(int meters) {
        double miles = meters / 1609.344;
        if (miles < 0.1) return Math.round(meters * 3.28084 / 50) * 50 + " ft";
        return String.format(Locale.US, miles < 10 ? "%.1f mi" : "%.0f mi", miles);
    }

    private static String time(long seconds) {
        long minutes = Math.max(1, Math.round(seconds / 60.0));
        return minutes < 60 ? minutes + " min" : minutes / 60 + " hr " + minutes % 60 + " min";
    }

    private static boolean empty(String s) { return s == null || s.trim().isEmpty(); }
    private static void add(StringBuilder b, String s) { if (b.length() > 0) b.append(" · "); b.append(s); }
}
