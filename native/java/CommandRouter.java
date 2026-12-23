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
    private static final String PLAY = "(?:putar|play|setel|mainkan|pasang)";
    private static final Pattern RX_NEW_ARTIST_1 = Pattern.compile("^(?:" + PLAY
            + "\\s+)?(?:lagu |album |rilisan )?(?:terbaru|rilis terbaru|rilis baru|paling baru|baru rilis|latest|newest)\\s+(?:dari\\s+|by\\s+)?(.+)$");
    private static final Pattern RX_NEW_ARTIST_2 = Pattern.compile("^" + PLAY
            + "\\s+(?:lagu |album )?(.+?)\\s+(?:terbaru|rilis terbaru|paling baru|baru rilis|latest)$");
    private static final Pattern RX_POP_ARTIST_1 = Pattern.compile("^(?:" + PLAY
            + "\\s+)?(?:lagu |hits )?(?:populer|terpopuler|popular|terbaik|top)\\s+(?:dari\\s+|by\\s+)?(.+)$");
    private static final Pattern RX_POP_ARTIST_2 = Pattern.compile("^" + PLAY
            + "\\s+(?:lagu )?(.+?)\\s+(?:populer|terpopuler|popular|terbaik|hits)$");
    private static final Pattern RX_TRENDING = Pattern.compile("^(?:" + PLAY
            + "\\s+)?(?:lagu |musik )?(?:yang )?(?:lagi |sedang )?(?:trending|viral|ramai|populer|terpopuler|popular|hits|top|tangga lagu|chart)(?: sekarang| saat ini| hari ini| indonesia)?$");
    private static final Pattern RX_NEWS = Pattern.compile("^(?:" + PLAY
            + "\\s+)?(?:lagu |musik )?(?:yang )?(?:rilis baru|terbaru|baru rilis|paling baru|new music|lagu baru)(?: sekarang| hari ini| indonesia)?$");

    private static final Pattern VOL_WORD = Pattern.compile("\\b(volume|suara)\\b");
    private static final Pattern VOL_UP = Pattern.compile(
            "\\b(naik|naikkan|naikin|tambah|tambahin|tambahkan|besar|besarkan|perbesar|keras|keraskan|up|increase|raise|louder)\\b");
    private static final Pattern VOL_DOWN = Pattern.compile(
            "\\b(turun|turunkan|turunin|kurang|kurangi|kecil|kecilkan|perkecil|pelan|pelankan|down|decrease|lower|quieter|softer)\\b");
    private static final Pattern VOL_STRONG = Pattern.compile(
            "\\b(keraskan|pelankan|kecilkan|louder|quieter|lebih keras|lebih pelan)\\b");
    private static final Pattern B_VOLUME = Pattern.compile("volume\\s+(\\d{1,3})");

    // Alamat halaman web; Worker AI hanya menerima permintaan dari origin ini.
    private static final String ORIGIN = "https://cal9630.github.io";

    // Kata yang menandakan permintaan bebas (suasana/aktivitas): butuh AI. Selain itu langsung cari lagunya.
    private static final Pattern FREEFORM = Pattern.compile(
            "\\b(yang|buat|untuk|santai|sedih|galau|semangat|tenang|belajar|kerja|tidur|olahraga|lari|masak|pagi|malam|"
                    + "playlist|mood|vibe|suasana|mirip|seperti|chill|relax|study|workout|sleep|happy|sad|something|like)\\b");

    private final SpotifyApi api;

    public CommandRouter(Context ctx) {
        this.api = new SpotifyApi(ctx);
    }

    // Status untuk menjaga musik tidak mati sendiri saat Cal mendengarkan
    private volatile boolean wasPlaying = false;
    private volatile boolean userPaused = false;

    private void markPaused() throws Exception {
        userPaused = true;
        api.pause();
    }

    /** Setelah Cal selesai mendengar: kalau musik tadi main lalu berhenti sendiri (bukan karena perintah jeda), lanjutkan. */
    public void guardResume() {
        boolean should = wasPlaying && !userPaused;
        wasPlaying = false;
        if (!should) return;
        for (int i = 0; i < 3; i++) {
            try {
                Thread.sleep(i == 0 ? 700 : 600);
            } catch (InterruptedException ignored) {
            }
            if (api.isPlaying()) return;
            try {
                api.resume();
            } catch (Exception ignored) {
            }
        }
    }

    /** Dipanggil berkala: kalau daftar lagu habis dan musik berhenti sendiri, lanjutkan dengan lagu serupa. */
    public void keepAlive() {
        try {
            String q = api.lastQuery;
            if (q == null || q.isEmpty() || userPaused) return;
            if (api.trackEnded()) api.playQuery(q);
        } catch (Exception ignored) {
        }
    }

    public void warm() {
        userPaused = false;
        wasPlaying = api.warm();
        String aiUrl = api.pref("aiUrl");
        if (!aiUrl.isEmpty()) {
            try {
                api.request("GET", aiUrl, null, null, null, ORIGIN, 1500, 1500);
            } catch (Exception ignored) {
            }
        }
    }

    public String handle(String raw, String lang) throws Exception {
        String text = raw.toLowerCase(Locale.ROOT).trim().replaceAll("[.!?,]", "").trim();
        if (text.isEmpty()) return "Perintah kosong";

        if (P_PAUSE.matcher(text).matches()) {
            markPaused();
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

        // Rilis terbaru dan lagu populer (tanpa AI)
        Matcher fm;
        if (RX_TRENDING.matcher(text).matches()) return api.trending("top");
        if (RX_NEWS.matcher(text).matches()) return api.trending("new");
        if ((fm = RX_NEW_ARTIST_1.matcher(text)).find() || (fm = RX_NEW_ARTIST_2.matcher(text)).find()) {
            return api.newestOf(fm.group(1));
        }
        if ((fm = RX_POP_ARTIST_1.matcher(text)).find() || (fm = RX_POP_ARTIST_2.matcher(text)).find()) {
            return "Memutar: " + api.playQuery("artist:\"" + fm.group(1).replace("\"", "") + "\"");
        }

        // Naik atau turun volume lewat suara, tanpa AI
        if (!B_PLAY.matcher(text).find() && !text.matches(".*\\d.*")
                && (VOL_WORD.matcher(text).find() || VOL_STRONG.matcher(text).find())) {
            boolean up = VOL_UP.matcher(text).find();
            boolean down = VOL_DOWN.matcher(text).find();
            if (up != down) {
                int pct = api.volumeStep(up ? 1 : -1);
                if (pct >= 0) return "Volume " + pct;
            }
        }

        // Jalur cepat: "putar <judul/artis>" yang jelas tidak perlu AI.
        Matcher fast = B_PLAY.matcher(text);
        if (fast.find() && !FREEFORM.matcher(text).find() && fast.group(1).split("\\s+").length <= 6) {
            return "Memutar: " + api.playQuery(fast.group(1));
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
            SpotifyApi.Resp r = api.request("POST", aiUrl, body.toString(), "application/json", null, ORIGIN, 4000, 6000);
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
                markPaused();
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
