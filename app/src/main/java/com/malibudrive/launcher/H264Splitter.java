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

    H264Splitter(Sink sink) { this.sink = sink; }

    void feed(byte[] data, int length) {
        if (size + length > LIMIT) { size = scan = 0; unitStart = nalStart = -1; hasPicture = key = false; }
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
        boolean slice = type >= 1 && type <= 5;
        boolean opens = type >= 6 && type <= 9 || slice && firstSlice;
        if (hasPicture && opens) start = emit(start);
        if (unitStart < 0) unitStart = start;
        nalStart = start;
        if (slice) { hasPicture = true; if (type == 5) key = true; }
    }

    /** Hands over [unitStart, end) and moves the rest to the front. Returns where end went. */
    private int emit(int end) {
        byte[] out = java.util.Arrays.copyOfRange(buf, unitStart, end);
        boolean wasKey = key;
        System.arraycopy(buf, end, buf, 0, size - end);
        size -= end;
        scan = Math.max(0, scan - end);
        unitStart = nalStart = -1;
        hasPicture = key = false;
        sink.picture(out, out.length, wasKey);
        return 0;
    }
}
