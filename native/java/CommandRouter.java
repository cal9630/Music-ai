package com.cal9630.musiksuara;

import android.content.Context;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Mengubah ucapan jadi aksi Spotify. Logikanya sama dengan di halaman web. */
public class CommandRouter {
    private static final Pattern P_PAUSE = Pattern.compile(
            "^(?!.*\\b(putar|play|menit|jam|detik|timer)\\b)(?:\\S+\\s+){0,3}?\\b(pause|stop|jeda|jedakan|berhenti|hentikan|diam)\\b(?:\\s+\\S+){0,3}$|^matikan (musik|lagu)$");
    private static final Pattern P_NEXT = Pattern.compile("^(?:(?:tolong|coba)\\s+)?(?:(?:lagu|musik|track|song)\\s+)?(?:next|skip|ganti|selanjutnya|berikutnya|lain|lompat|lewati)(?:\\s+(?:lagu|musik|track|song))?(?:\\s+(?:ini|lain|berikutnya|selanjutnya))?(?:\\s+(?:ya|dong|aja|saja|deh))?$");
    private static final Pattern P_PREV = Pattern.compile("^(?:(?:tolong|coba)\\s+)?(?:(?:kembali|balik|mundur)\\s+ke\\s+)?(?:(?:lagu|musik|track|song)\\s+)?(?:previous|back|sebelumnya|kembali|balik|mundur|tadi)(?:\\s+(?:lagu|musik|track|song|tadi|sebelumnya))?(?:\\s+(?:ya|dong|aja|saja|deh))?$");
    private static final Pattern P_RESUME = Pattern.compile("^(?:(?:tolong|coba)\\s+)?(?:play|putar|lanjut|lanjutkan|mulai|resume|mainkan|nyalakan)(?:\\s+(?:lagi|musik|lagunya|lagu|music|ya|dong|aja|saja|deh))*$");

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
    private static final Pattern X_DURATION = Pattern.compile(
            "(\\d{1,3})\\s*(menit|jam|detik|minute|minutes|hour|hours|second|seconds)");
    private static final Pattern X_TIMER_WORD = Pattern.compile(
            "\\b(timer|matikan|mati|berhenti|hentikan|stop|sleep|tidur|tidurkan)\\b");
    private static final Pattern X_CANCEL = Pattern.compile("\\b(batal|batalkan|hapus|cancel)\\b.*\\btimer\\b|\\btimer\\b.*\\b(batal|batalkan|cancel)\\b");
    private static final Pattern X_REPEAT_WORD = Pattern.compile("\\b(terus|selalu|repeat|loop|berulang)\\b");
    private static final Pattern X_REPEAT_ALL = Pattern.compile("\\b(playlist|album|semua|daftar)\\b");
    private static final Pattern X_OFFWORD = Pattern.compile("\\b(matikan|mati|jangan|tanpa|off|stop|hentikan|batal)\\b");
    private static final Pattern X_RESTART = Pattern.compile("\\b(ulangi|ulang|replay|restart)\\b|\\bdari awal\\b|\\bawal lagi\\b");
    private static final Pattern X_SHUFFLE = Pattern.compile("\\b(acak|shuffle)\\b");
    private static final Pattern X_SEEK = Pattern.compile("\\b(maju|mundur|majukan|mundurkan)\\b");
    private static final Pattern X_LIKE = Pattern.compile("\\b(suka|like|simpan|favorit)\\b");
    private static final Pattern X_NOT_LIKE = Pattern.compile("\\b(tidak|gak|nggak|ga|jangan|hapus|batal|unlike)\\b");
    private static final Pattern MOOD_PREFIX = Pattern.compile(
            "^(?:putar|setel|mainkan|play)\\s+(?:lagu\\s+|musik\\s+)?(?:yang\\s+|untuk\\s+|buat\\s+|suasana\\s+)(.+)$");
    private static final String[][] MOODS = {
        {"santai|rileks|relax|chill|tenang|menenangkan", "chill relax acoustic", "santai"},
        {"semangat|olahraga|gym|workout|lari|joging", "workout energy", "semangat"},
        {"fokus|belajar|kerja|konsentrasi", "focus lofi instrumental", "fokus"},
        {"sedih|galau|patah hati", "sad heartbreak songs", "sedih"},
        {"tidur|pengantar tidur", "sleep calm piano", "tidur"},
        {"pesta|dance|joget", "party dance hits", "pesta"},
        {"romantis|cinta", "romantic love songs", "romantis"},
        {"perjalanan|mengemudi|road trip", "road trip driving", "perjalanan"},
        {"bahagia|ceria|gembira", "happy feel good", "ceria"},
    };
    private static final Pattern B_VOLUME = Pattern.compile("volume\\s+(\\d{1,3})");

    // Alamat halaman web; Worker AI hanya menerima permintaan dari origin ini.
    private static final String ORIGIN = "https://cal9630.github.io";

    // Kata yang menandakan permintaan bebas (suasana/aktivitas): butuh AI. Selain itu langsung cari lagunya.
    private static final Pattern FREEFORM = Pattern.compile(
            "\\b(yang|buat|untuk|santai|sedih|galau|semangat|tenang|belajar|kerja|tidur|olahraga|lari|masak|pagi|malam|"
                    + "playlist|mood|vibe|suasana|mirip|seperti|chill|relax|study|workout|sleep|happy|sad|something|like)\\b");

    private final SpotifyApi api;
    private final Context ctx;

    public CommandRouter(Context ctx) {
        this.ctx = ctx.getApplicationContext();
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

    private static int toMinutes(int n, String unit) {
        if (unit.startsWith("jam") || unit.startsWith("hour")) return n * 60;
        if (unit.startsWith("detik") || unit.startsWith("second")) return Math.max(1, n / 60);
        return n;
    }

    /** Perintah tambahan yang tidak perlu AI: pengatur tidur, ulangi, acak, maju/mundur, suka. Null bila bukan. */
    private String extras(String text) throws Exception {
        if ((B_PLAY.matcher(text).find() && !text.matches("^(putar|play) ulang( lagu)?( ini)?$"))
                || B_QUEUE.matcher(text).find()) return null;
        Matcher d = X_DURATION.matcher(text);

        if (X_CANCEL.matcher(text).find()) {
            SleepTimer.cancel();
            return "Timer tidur dibatalkan";
        }
        if (d.find() && X_TIMER_WORD.matcher(text).find() && !X_SEEK.matcher(text).find()) {
            int mins = toMinutes(Integer.parseInt(d.group(1)), d.group(2));
            SleepTimer.set(ctx, mins);
            return "Musik berhenti " + mins + " menit lagi";
        }
        if (X_SHUFFLE.matcher(text).find()) {
            boolean on = !X_OFFWORD.matcher(text).find();
            api.shuffle(on);
            return on ? "Acak menyala" : "Acak mati";
        }
        if (X_RESTART.matcher(text).find() || X_REPEAT_WORD.matcher(text).find()) {
            boolean rep = X_REPEAT_WORD.matcher(text).find() || X_REPEAT_ALL.matcher(text).find()
                    || X_OFFWORD.matcher(text).find();
            if (rep) {
                if (X_OFFWORD.matcher(text).find()) {
                    api.repeat("off");
                    return "Ulang mati";
                }
                if (X_REPEAT_ALL.matcher(text).find()) {
                    api.repeat("context");
                    return "Mengulang daftar putar";
                }
                api.repeat("track");
                return "Mengulang lagu ini";
            }
            api.seek(0);
            return "Lagu diulang dari awal";
        }
        if (X_SEEK.matcher(text).find()) {
            boolean fwd = text.contains("maju");
            int secs = fwd ? 30 : 10;
            if (d.reset().find()) {
                int n = Integer.parseInt(d.group(1));
                String u = d.group(2);
                secs = (u.startsWith("menit") || u.startsWith("minute")) ? n * 60
                        : (u.startsWith("jam") || u.startsWith("hour")) ? n * 3600 : n;
            }
            long cur = api.progressMs();
            if (cur < 0) return "Tidak ada lagu yang sedang diputar";
            api.seek(cur + (fwd ? 1 : -1) * secs * 1000L);
            return (fwd ? "Maju " : "Mundur ") + secs + " detik";
        }
        if (X_LIKE.matcher(text).find() && !X_NOT_LIKE.matcher(text).find()
                && (text.contains("lagu") || text.contains("ini"))) {
            return "Disukai: " + api.likeCurrent();
        }
        return null;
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

        if (P_PAUSE.matcher(text).find()) {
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

        String extra = extras(text);
        if (extra != null) return extra;

        Matcher mm = MOOD_PREFIX.matcher(text);
        if (mm.find() && mm.group(1).split("\\s+").length <= 4) {
            for (String[] md : MOODS) {
                if (Pattern.compile("\\b(" + md[0] + ")\\b").matcher(mm.group(1)).find()) {
                    api.playQuery(md[1]);
                    return "Suasana " + md[2];
                }
            }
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
