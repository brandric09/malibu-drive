package com.malibudrive.launcher;

import java.io.ByteArrayOutputStream;

/** Cuts a raw Annex-B H.264 stream into whole pictures. Pure and testable. */
final class H264Splitter {
    interface Sink { void picture(byte[] data, int length, boolean key); }

    private static final int LIMIT = 4 * 1024 * 1024;
    private final Sink sink;
    private byte[] buf = new byte[256 * 1024];
    private int size, scan;
    private int unitStart = -1;      // where the current picture begins
    private int nalStart = -1;       // start code of the NAL being read
    private boolean hasPicture, key;
    private int nalType, unitSets;   // 1 = has SPS, 2 = has PPS
    private byte[] sps, pps;         // may arrive long before the picture that needs them

    H264Splitter(Sink sink) { this.sink = sink; }

    void feed(byte[] data, int length) {
        if (size + length > LIMIT) { size = scan = 0; unitStart = nalStart = -1; hasPicture = key = false; unitSets = 0; }
        if (size + length > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(buf.length * 2, size + length));
        System.arraycopy(data, 0, buf, size, length);
        size += length;
        // The type and first slice bits sit in the two bytes after a 3-byte start code.
        while (scan + 4 < size) {
            if (buf[scan] == 0 && buf[scan + 1] == 0 && buf[scan + 2] == 1) {
                int start = scan > 0 && buf[scan - 1] == 0 ? scan - 1 : scan;
                onNal(start, buf[scan + 3] & 31, (buf[scan + 4] & 0x80) != 0);
                scan += 3;
            } else scan++;
        }
    }

    /** The sender went quiet, so what has arrived is a complete picture. */
    void flush() { if (hasPicture) emit(size); }

    private void onNal(int start, int type, boolean firstSlice) {
        if (nalStart >= 0 && nalType == 7) sps = java.util.Arrays.copyOfRange(buf, nalStart, start);
        if (nalStart >= 0 && nalType == 8) pps = java.util.Arrays.copyOfRange(buf, nalStart, start);
        boolean slice = type >= 1 && type <= 5;
        boolean opens = type >= 6 && type <= 9 || slice && firstSlice;
        if (hasPicture && opens) start = emit(start);
        if (unitStart < 0) unitStart = start;
        nalStart = start;
        nalType = type;
        if (type == 7) unitSets |= 1;
        if (type == 8) unitSets |= 2;
        if (slice) { hasPicture = true; if (type == 5) key = true; }
    }

    /** Hands over [unitStart, end) and moves the rest to the front. Returns where end went. */
    private int emit(int end) {
        byte[] out = java.util.Arrays.copyOfRange(buf, unitStart, end);
        boolean wasKey = key;
        // A key picture without its own decoding instructions gets the last ones in front.
        if (wasKey && unitSets != 3 && sps != null && pps != null) {
            byte[] whole = new byte[sps.length + pps.length + out.length];
            System.arraycopy(sps, 0, whole, 0, sps.length);
            System.arraycopy(pps, 0, whole, sps.length, pps.length);
            System.arraycopy(out, 0, whole, sps.length + pps.length, out.length);
            out = whole;
        }
        unitSets = 0;
        System.arraycopy(buf, end, buf, 0, size - end);
        size -= end;
        scan = Math.max(0, scan - end);
        unitStart = nalStart = -1;
        hasPicture = key = false;
        sink.picture(out, out.length, wasKey);
        return 0;
    }
}
