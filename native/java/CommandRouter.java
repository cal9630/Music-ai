package com.cal9630.musiksuara;

import android.content.Context;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Mengubah ucapan jadi aksi Spotify. Logikanya sama dengan di halaman web. */
public class CommandRouter {
    private static final Pattern P_PAUSE = Pattern.compile("^(pause|stop|jeda|berhenti|hentikan|diam)$");
    private static final Pattern P_NEXT = Pattern.compile("^(next|skip|ganti|selanjutnya|berikutnya)$");
    private static final Pattern P_PREV = Pattern.compile("^(previous|back|sebelumnya|kembali|balik)$");
    private static final Pattern P_RESUME = Pattern.compile("^(play|putar|lanjut|lanjutkan|mulai|resume)$");

    private static final Pattern B_PLAY = Pattern.compile("^(?:putar|play|setel|mainkan|pasang)\\s+(.+)");
    private static final Pattern B_QUEUE = Pattern.compile("^(?:antri|antre|queue|add)\\s+(.+)");
    private static final Pattern B_VOLUME = Pattern.compile("volume\\s+(\\d{1,3})");

    // Alamat halaman web; Worker AI hanya menerima permintaan dari origin ini.
    private static final String ORIGIN = "https://cal9630.github.io";

    private final SpotifyApi api;

    public CommandRouter(Context ctx) {
        this.api = new SpotifyApi(ctx);
    }

    public String handle(String raw, String lang) throws Exception {
        String text = raw.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?,]", "").trim();
        if (text.isEmpty()) return "Perintah kosong";

        if (P_PAUSE.matcher(text).matches()) {
            api.pause();
            return "Jeda";
        }
        if (P_NEXT.matcher(text).matches()) {
            api.next();
            return "Lagu berikutnya";
        }
        if (P_PREV.matcher(text).matches()) {
            api.prev();
            return "Lagu sebelumnya";
        }
        if (P_RESUME.matcher(text).matches()) {
            api.resume();
            return "Lanjut memutar";
        }

        String aiUrl = api.pref("aiUrl");
        if (!aiUrl.isEmpty()) {
            String r = viaAi(text, lang, aiUrl);
            if (r != null) return r;
        }
        return basic(text);
    }

    /** Mengembalikan null kalau AI tidak terjangkau, supaya jatuh ke perintah dasar. */
    private String viaAi(String text, String lang, String aiUrl) throws Exception {
        JSONObject cmd;
        try {
            JSONObject body = new JSONObject().put("text", text).put("lang", lang);
            SpotifyApi.Resp r = api.request("POST", aiUrl, body.toString(), "application/json", null, ORIGIN);
            if (r.code != 200) return null;
            cmd = new JSONObject(r.body);
        } catch (Exception e) {
            return null;
        }
        String action = cmd.optString("action", "unknown");
        String query = cmd.optString("query", "");
        switch (action) {
            case "play":
                if (query.isEmpty()) return "Belum paham maksudnya";
                if ("playlist".equals(cmd.optString("type"))) return "Memutar " + api.playPlaylist(query);
                return "Memutar: " + api.playQuery(query);
            case "queue":
                if (query.isEmpty()) return "Belum paham maksudnya";
                return "Antrean: " + api.queueQuery(query);
            case "pause":
                api.pause();
                return "Jeda";
            case "resume":
                api.resume();
                return "Lanjut memutar";
            case "next":
                api.next();
                return "Lagu berikutnya";
            case "previous":
                api.prev();
                return "Lagu sebelumnya";
            case "volume":
                int v = cmd.optInt("volume", 50);
                api.volume(v);
                return "Volume " + v;
            default:
                return "Belum paham maksudnya";
        }
    }

    private String basic(String text) throws Exception {
        Matcher m;
        if ((m = B_PLAY.matcher(text)).find()) return "Memutar: " + api.playQuery(m.group(1));
        if ((m = B_QUEUE.matcher(text)).find()) return "Antrean: " + api.queueQuery(m.group(1));
        if ((m = B_VOLUME.matcher(text)).find()) {
            int v = Integer.parseInt(m.group(1));
            api.volume(v);
            return "Volume " + v;
        }
        return "Perintah belum dikenali";
    }
}
