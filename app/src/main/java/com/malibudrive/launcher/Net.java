package com.malibudrive.launcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

/** The only way out to the internet: weather, street map, road to the destination and song covers, nothing else. */
final class Net {
    static final class Missing extends IOException { Missing(int code) { super("answer " + code); } }

    static boolean known(String host) {
        return host.equals("api.open-meteo.com") || host.equals("tile.openstreetmap.org")
                || host.equals("nominatim.openstreetmap.org")
                || host.equals("router.project-osrm.org") || host.equals("itunes.apple.com") || host.endsWith(".mzstatic.com");
    }

    static byte[] get(String address, int most) throws IOException {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol()) || !known(url.getHost())) throw new IOException("not allowed");
        HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        c.setRequestProperty("User-Agent", "MalibuDrive/1.2 (+https://github.com/brandric09/malibu-drive)");
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new Missing(code);
            if (code != 200) throw new IOException("answer " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) {
                    if (out.size() + n > most) throw new IOException("too large");
                    out.write(b, 0, n);
                }
                return out.toByteArray();
            }
        } finally { c.disconnect(); }
    }

    private Net() {}
}
