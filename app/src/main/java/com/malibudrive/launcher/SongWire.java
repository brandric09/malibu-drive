package com.malibudrive.launcher;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/** What the phone helper and the radio say to each other: the playing song and its picture. Pure and testable. */
public final class SongWire {
    /** Marks the helper among all Bluetooth devices around. */
    public static final UUID ID = UUID.fromString("6d616c69-6275-4472-9176-65536f6e6731");
    /** The line for radios whose Android is too old for a direct Bluetooth channel. */
    public static final UUID LINE = UUID.fromString("6d616c69-6275-4472-9176-65536f6e6732");
    public static final UUID SWITCH = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    /** First byte of what the helper announces; the channel number follows in two bytes. */
    public static final byte VERSION = 1;
    private static final int MARK = 0x4D445331;   // "MDS1"
    private static final int MOST = 1024 * 1024;

    public final String title, shownTitle, artist;
    public final byte[] picture;

    public SongWire(String title, String shownTitle, String artist, byte[] picture) {
        this.title = title == null ? "" : title;
        this.shownTitle = shownTitle == null ? "" : shownTitle;
        this.artist = artist == null ? "" : artist;
        this.picture = picture == null ? new byte[0] : picture;
    }

    public void write(DataOutputStream out) throws IOException {
        out.writeInt(MARK);
        out.writeByte(1);
        out.writeUTF(cut(title)); out.writeUTF(cut(shownTitle)); out.writeUTF(cut(artist));
        out.writeInt(picture.length);
        out.write(picture);
        out.flush();
    }

    /** Sent when nothing changes, so each side notices when the other is gone. */
    public static void ping(DataOutputStream out) throws IOException {
        out.writeInt(MARK);
        out.writeByte(0);
        out.flush();
    }

    /** The next song, or null for a ping. */
    public static SongWire read(DataInputStream in) throws IOException {
        if (in.readInt() != MARK) throw new IOException("not the helper");
        int kind = in.readUnsignedByte();
        if (kind == 0) return null;
        if (kind != 1) throw new IOException("newer helper");
        String title = in.readUTF(), shown = in.readUTF(), artist = in.readUTF();
        int size = in.readInt();
        if (size < 0 || size > MOST) throw new IOException("picture too large");
        byte[] picture = new byte[size];
        in.readFully(picture);
        return new SongWire(title, shown, artist, picture);
    }

    private static String cut(String s) { return s.length() > 300 ? s.substring(0, 300) : s; }
}
