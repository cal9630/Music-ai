package com.cal9630.musiksuara;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pemanggil Spotify Web API dari sisi native, supaya perintah suara tetap jalan
 * saat layar mati (WebView bisa dijeda Android di latar belakang).
 * Token disalin dari halaman web lewat VoiceServicePlugin dan diperbarui di sini.
 */
public class SpotifyApi {
    public static final String PREFS = "voice_prefs";
    private final Context appCtx;
    private final SharedPreferences sp;

    public static class Resp {
        public int code;
        public String body = "";
    }

    public SpotifyApi(Context ctx) {
        appCtx = ctx.getApplicationContext();
        sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Versi ringan: tanpa akun Spotify, hanya mengirim tombol media ke aplikasi musik yang sedang aktif. */
    public boolean lite() {
        return sp.getBoolean("lite", false);
    }

    private void mediaKey(int code) {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            long t = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        } catch (Exception ignored) {
        }
    }

    public String pref(String key) {
        return sp.getString(key, "");
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public Resp request(String method, String url, String body, String contentType, String bearer, String origin)
            throws IOException {
        return request(method, url, body, contentType, bearer, origin, 10000, 15000);
    }

    public Resp request(String method, String url, String body, String contentType, String bearer, String origin,
                        int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestMethod(method);
            if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
            if (origin != null) c.setRequestProperty("Origin", origin);
            if (!"GET".equals(method)) {
                byte[] data = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", contentType == null ? "application/json" : contentType);
                c.setFixedLengthStreamingMode(data.length);
                OutputStream os = c.getOutputStream();
                os.write(data);
                os.close();
            }
            Resp r = new Resp();
            r.code = c.getResponseCode();
            InputStream is = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                r.body = bos.toString("UTF-8");
            }
            return r;
        } finally {
            c.disconnect();
        }
    }

    public synchronized String token() throws Exception {
        String access = sp.getString("accessToken", "");
        long exp = sp.getLong("expiresAt", 0L);
        if (!access.isEmpty() && System.currentTimeMillis() < exp) return access;

        String refresh = sp.getString("refreshToken", "");
        String cid = sp.getString("clientId", "");
        if (refresh.isEmpty() || cid.isEmpty()) throw new Exception("Belum login. Buka aplikasi dan login Spotify dulu.");

        String form = "grant_type=refresh_token&refresh_token=" + enc(refresh) + "&client_id=" + enc(cid);
        Resp r = request("POST", "https://accounts.spotify.com/api/token", form,
                "application/x-www-form-urlencoded", null, null);
        JSONObject j = new JSONObject(r.body);
        if (!j.has("access_token")) throw new Exception("Login Spotify kedaluwarsa. Buka aplikasi dan login lagi.");

        SharedPreferences.Editor e = sp.edit();
        e.putString("accessToken", j.getString("access_token"));
        e.putLong("expiresAt", System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L - 60000L);
        if (j.has("refresh_token")) e.putString("refreshToken", j.getString("refresh_token"));
        e.apply();
        return j.getString("access_token");
    }

    static String errorMsg(Resp r) {
        try {
            JSONObject j = new JSONObject(r.body);
            JSONObject e = j.optJSONObject("error");
            if (e != null) return e.optString("message", "Error " + r.code);
        } catch (Exception ignored) {
        }
        return "Error " + r.code;
    }

    Resp api(String method, String path, String json) throws Exception {
        if (lite()) throw new Exception("Versi ringan hanya untuk jeda, lanjut, berikutnya, sebelumnya, dan volume.");
        String t = token();
        Resp r = request(method, "https://api.spotify.com/v1" + path, json, "application/json", t, null);
        if (r.code == 401) {
            sp.edit().putLong("expiresAt", 0L).apply();
            t = token();
            r = request(method, "https://api.spotify.com/v1" + path, json, "application/json", t, null);
        }
        return r;
    }

    private JSONArray listDevices() throws Exception {
        Resp r = api("GET", "/me/player/devices", null);
        if (r.code >= 400) throw new Exception(errorMsg(r));
        JSONArray d = new JSONObject(r.body).optJSONArray("devices");
        return d == null ? new JSONArray() : d;
    }

    /** Spotify yang "tertidur" hilang dari daftar perangkat. Tombol media Play bisa membangunkannya. */
    public void wakeSpotify() {
        try {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            long t = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0));
        } catch (Exception ignored) {
        }
    }

    private void ensureDevice() throws Exception {
        JSONArray devices = listDevices();
        if (devices.length() == 0) {
            wakeSpotify();
            for (int i = 0; i < 3 && devices.length() == 0; i++) {
                Thread.sleep(2000);
                devices = listDevices();
            }
        }
        if (devices.length() == 0) {
            throw new Exception("Spotify tertidur. Buka aplikasi Spotify sekali, lalu coba lagi. Izinkan Spotify berjalan di latar belakang agar tidak terulang.");
        }
        boolean active = false;
        for (int i = 0; i < devices.length(); i++) {
            if (devices.getJSONObject(i).optBoolean("is_active")) active = true;
        }
        if (!active) {
            JSONObject body = new JSONObject()
                    .put("device_ids", new JSONArray().put(devices.getJSONObject(0).getString("id")))
                    .put("play", false);
            api("PUT", "/me/player", body.toString());
        }
    }

    Resp player(String method, String path, String json) throws Exception {
        Resp r = api(method, path, json);
        if (r.code == 404) {
            ensureDevice();
            r = api(method, path, json);
        }
        if (r.code >= 400) throw new Exception(errorMsg(r));
        return r;
    }

    // ---------- Aksi musik ----------
    /** Dipanggil saat kata pemicu terdengar: menyiapkan token dan koneksi, dan mencatat apakah musik sedang main. */
    public boolean warm() {
        return isPlaying();
    }

    public boolean isPlaying() {
        if (lite()) {
            AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
            return am.isMusicActive();
        }
        try {
            Resp r = api("GET", "/me/player", null);
            if (r.code == 200 && r.body != null && !r.body.trim().isEmpty()) {
                return new JSONObject(r.body).optBoolean("is_playing", false);
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public void resume() throws Exception {
        if (lite()) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); return; }
        player("PUT", "/me/player/play", null);
    }

    public void pause() throws Exception {
        if (lite()) { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); return; }
        Resp r = api("PUT", "/me/player/pause", null);
        if (r.code == 404) return; // tidak ada yang diputar: jangan membangunkan Spotify hanya untuk berhenti
        if (r.code >= 400) throw new Exception(errorMsg(r));
    }

    public void next() throws Exception {
        if (lite()) { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); return; }
        player("POST", "/me/player/next", null);
    }

    public void prev() throws Exception {
        if (lite()) { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); return; }
        player("POST", "/me/player/previous", null);
    }

    /** Posisi lagu sekarang dalam milidetik, atau -1 bila tidak diketahui. */
    public long progressMs() {
        try {
            Resp r = api("GET", "/me/player", null);
            if (r.code == 200 && r.body != null && !r.body.trim().isEmpty()) {
                return new JSONObject(r.body).optLong("progress_ms", -1);
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    public void seek(long ms) throws Exception {
        player("PUT", "/me/player/seek?position_ms=" + Math.max(0, ms), null);
    }

    public void shuffle(boolean on) throws Exception {
        player("PUT", "/me/player/shuffle?state=" + on, null);
    }

    /** mode: track, context, atau off. */
    public void repeat(String mode) throws Exception {
        player("PUT", "/me/player/repeat?state=" + mode, null);
    }

    /** Menyimpan lagu yang sedang diputar ke Lagu yang Disukai. Mengembalikan namanya. */
    public String likeCurrent() throws Exception {
        Resp r = api("GET", "/me/player", null);
        JSONObject item = (r.code == 200 && r.body != null && !r.body.trim().isEmpty())
                ? new JSONObject(r.body).optJSONObject("item") : null;
        if (item == null) throw new Exception("Tidak ada lagu yang sedang diputar");
        Resp s = api("PUT", "/me/library?uris=" + enc(item.getString("uri")), null);
        if (s.code == 401 || s.code == 403) {
            throw new Exception("Izin Perpustakaan belum ada. Keluar dari akun di Profil, lalu masuk lagi");
        }
        if (s.code >= 400) throw new Exception(errorMsg(s));
        return label(item);
    }

    public void volume(int n) throws Exception {
        n = Math.max(0, Math.min(100, n));
        if (appCtx != null) {
            // Volume media HP: lebih andal daripada volume lewat Spotify.
            android.media.AudioManager am =
                    (android.media.AudioManager) appCtx.getSystemService(android.content.Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(max * n / 100f), 0);
            return;
        }
        player("PUT", "/me/player/volume?volume_percent=" + n, null);
    }

    /** Naik (dir=1) atau turun (dir=-1) sekitar 15% volume media HP. Mengembalikan persen baru, atau -1 bila tidak bisa. */
    public int volumeStep(int dir) {
        if (appCtx == null) return -1;
        android.media.AudioManager am =
                (android.media.AudioManager) appCtx.getSystemService(android.content.Context.AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        int step = Math.max(1, Math.round(max * 0.15f));
        int next = Math.max(0, Math.min(max, cur + dir * step));
        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, next, 0);
        return Math.round(next * 100f / max);
    }

    private JSONObject firstTrack(String q) throws Exception {
        Resp r = api("GET", "/search?type=track&limit=1&q=" + enc(q), null);
        if (r.code >= 400) throw new Exception(errorMsg(r));
        JSONArray items = new JSONObject(r.body).getJSONObject("tracks").getJSONArray("items");
        if (items.length() == 0) throw new Exception("Lagu \"" + q + "\" tidak ditemukan");
        return items.getJSONObject(0);
    }

    private static String label(JSONObject t) throws Exception {
        return t.getString("name") + " - " + t.getJSONArray("artists").getJSONObject(0).getString("name");
    }

    private JSONArray searchTracks(String q, int limit) throws Exception {
        Resp r = api("GET", "/search?type=track&limit=" + limit + "&q=" + enc(q), null);
        if (r.code >= 400) throw new Exception(errorMsg(r));
        return new JSONObject(r.body).getJSONObject("tracks").getJSONArray("items");
    }

    /** Memutar lagu terbaik lalu lagu lain dari artis yang sama, supaya musik tidak berhenti setelah satu lagu. */
    private static java.util.Set<String> tokens(String s) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (String t : s.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").trim().split("\\s+")) {
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** Pilih hasil yang paling cocok dengan ucapan (judul dan artis), bukan sekadar urutan pertama. */
    static JSONObject bestMatch(JSONArray items, String q) {
        JSONObject best = null;
        double bestScore = -1;
        java.util.Set<String> qt = tokens(q);
        for (int i = 0; i < items.length(); i++) {
            JSONObject t = items.optJSONObject(i);
            if (t == null) continue;
            if (best == null) best = t;
            if (q.indexOf(':') >= 0 || qt.isEmpty()) continue; // pencarian khusus (artist:"..."): ikuti urutan Spotify
            StringBuilder all = new StringBuilder(t.optString("name"));
            JSONArray ar = t.optJSONArray("artists");
            for (int k = 0; ar != null && k < ar.length(); k++) {
                JSONObject a = ar.optJSONObject(k);
                if (a != null) all.append(' ').append(a.optString("name"));
            }
            java.util.Set<String> at = tokens(all.toString());
            java.util.Set<String> nt = tokens(t.optString("name"));
            int hit = 0;
            for (String w : qt) if (at.contains(w)) hit++;
            int nameHit = 0;
            for (String w : nt) if (qt.contains(w)) nameHit++;
            double score = (double) hit / qt.size() + (nt.isEmpty() ? 0 : 0.3 * nameHit / nt.size());
            if (score > bestScore) {
                bestScore = score;
                best = t;
            }
        }
        return best;
    }

    /** Pencarian terakhir yang kita putar, dipakai untuk melanjutkan musik saat daftar putar habis. */
    public volatile String lastQuery = "";

    /** Benar bila lagu terakhir sudah habis dan Spotify berhenti sendiri (bukan dijeda orang). */
    public boolean trackEnded() {
        if (lite()) return false;
        try {
            Resp r = api("GET", "/me/player", null);
            if (r.code != 200 || r.body == null || r.body.trim().isEmpty()) return false;
            JSONObject o = new JSONObject(r.body);
            if (o.optBoolean("is_playing", false)) return false;
            JSONObject item = o.optJSONObject("item");
            if (item == null) return false;
            long dur = item.optLong("duration_ms", 0);
            long pos = o.optLong("progress_ms", 0);
            return dur > 0 && (pos == 0 || pos >= dur - 3000);
        } catch (Exception e) {
            return false;
        }
    }

    public String playQuery(String q) throws Exception {
        if (q != null && !q.isEmpty()) lastQuery = q;
        JSONArray items = searchTracks(q, 10);
        JSONObject first = bestMatch(items, q);
        if (first == null) throw new Exception("Lagu \"" + q + "\" tidak ditemukan");

        LinkedHashSet<String> uris = new LinkedHashSet<>();
        uris.add(first.getString("uri"));
        for (int i = 0; i < items.length(); i++) {
            JSONObject t = items.optJSONObject(i);
            if (t != null) uris.add(t.getString("uri"));
        }
        // Hasil pencarian sudah cukup untuk beberapa lagu: langsung putar tanpa pencarian kedua (lebih cepat).
        if (uris.size() < 6) {
            try {
                String artist = first.getJSONArray("artists").getJSONObject(0).getString("name").replace("\"", "");
                JSONArray more = searchTracks("artist:\"" + artist + "\"", 10);
                for (int i = 0; i < more.length(); i++) {
                    JSONObject t = more.optJSONObject(i);
                    if (t != null) uris.add(t.getString("uri"));
                }
            } catch (Exception ignored) {
                // gagal cari lagu lain: tetap lanjut dengan hasil pencarian awal
            }
        }
        JSONArray list = new JSONArray();
        int n = 0;
        for (String u : uris) {
            if (n++ >= 20) break;
            list.put(u);
        }
        player("PUT", "/me/player/play", new JSONObject().put("uris", list).toString());
        return label(first);
    }

    /** Rilis terbaru seorang artis: putar lagu dari 2 album/single paling baru. */
    public String newestOf(String name) throws Exception {
        Resp a = api("GET", "/search?type=artist&limit=1&q=" + enc(name), null);
        if (a.code >= 400) throw new Exception(errorMsg(a));
        JSONArray artists = new JSONObject(a.body).getJSONObject("artists").getJSONArray("items");
        JSONObject artist = null;
        for (int i = 0; i < artists.length() && artist == null; i++) artist = artists.optJSONObject(i);
        if (artist == null) return playQuery(name);

        Resp r = api("GET", "/artists/" + artist.getString("id") + "/albums?include_groups=album,single&limit=10", null);
        if (r.code >= 400) throw new Exception(errorMsg(r));
        JSONArray items = new JSONObject(r.body).optJSONArray("items");
        java.util.ArrayList<JSONObject> albums = new java.util.ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o != null) albums.add(o);
            }
        }
        if (albums.isEmpty()) return playQuery(name);
        java.util.Collections.sort(albums, (x, y) -> y.optString("release_date").compareTo(x.optString("release_date")));
        JSONArray uris = new JSONArray();
        for (int i = 0; i < albums.size() && i < 2; i++) {
            Resp tr = api("GET", "/albums/" + albums.get(i).getString("id") + "/tracks?limit=30", null);
            if (tr.code >= 400) continue;
            JSONArray ti = new JSONObject(tr.body).optJSONArray("items");
            for (int k = 0; ti != null && k < ti.length() && uris.length() < 25; k++) {
                JSONObject t = ti.optJSONObject(k);
                if (t != null) uris.put(t.getString("uri"));
            }
        }
        if (uris.length() == 0) return playQuery(name);
        player("PUT", "/me/player/play", new JSONObject().put("uris", uris).toString());
        return "Terbaru: " + albums.get(0).optString("name") + " - " + artist.optString("name");
    }

    /** Lagu populer: playlist resmi Spotify kalau ada, kalau tidak lagu tahun ini; kind "new" memakai rilis baru. */
    public String trending(String kind) throws Exception {
        String[] queries = "new".equals(kind)
                ? new String[]{"New Music Friday Indonesia", "Rilis Baru Indonesia"}
                : new String[]{"Top 50 Indonesia", "Top Hits Indonesia"};
        for (String q : queries) {
            try {
                Resp r = api("GET", "/search?type=playlist&limit=10&q=" + enc(q), null);
                if (r.code >= 400) continue;
                JSONArray items = new JSONObject(r.body).getJSONObject("playlists").getJSONArray("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject p = items.optJSONObject(i); // bisa null
                    if (p == null) continue;
                    JSONObject owner = p.optJSONObject("owner");
                    if (owner != null && "spotify".equals(owner.optString("id"))) {
                        player("PUT", "/me/player/play", new JSONObject().put("context_uri", p.getString("uri")).toString());
                        return "Playlist: " + p.optString("name", q);
                    }
                }
            } catch (Exception ignored) {
                // coba cara lain
            }
        }
        if ("new".equals(kind)) {
            try {
                Resp r = api("GET", "/search?type=album&limit=5&q=" + enc("tag:new"), null);
                if (r.code < 400) {
                    JSONArray al = new JSONObject(r.body).getJSONObject("albums").getJSONArray("items");
                    JSONArray uris = new JSONArray();
                    int used = 0;
                    for (int i = 0; i < al.length() && used < 2; i++) {
                        JSONObject o = al.optJSONObject(i);
                        if (o == null) continue;
                        used++;
                        Resp tr = api("GET", "/albums/" + o.getString("id") + "/tracks?limit=20", null);
                        if (tr.code >= 400) continue;
                        JSONArray ti = new JSONObject(tr.body).optJSONArray("items");
                        for (int k = 0; ti != null && k < ti.length() && uris.length() < 20; k++) {
                            JSONObject t = ti.optJSONObject(k);
                            if (t != null) uris.put(t.getString("uri"));
                        }
                    }
                    if (uris.length() > 0) {
                        player("PUT", "/me/player/play", new JSONObject().put("uris", uris).toString());
                        return "Rilis baru";
                    }
                }
            } catch (Exception ignored) {
                // lanjut ke cara terakhir
            }
        }
        return playQuery("year:" + java.util.Calendar.getInstance().get(java.util.Calendar.YEAR));
    }

    public String queueQuery(String q) throws Exception {
        JSONObject t = firstTrack(q);
        player("POST", "/me/player/queue?uri=" + enc(t.getString("uri")), null);
        return label(t);
    }

    public String playPlaylist(String q) throws Exception {
        try {
            Resp r = api("GET", "/search?type=playlist&limit=5&q=" + enc(q), null);
            if (r.code < 400) {
                JSONArray items = new JSONObject(r.body).getJSONObject("playlists").getJSONArray("items");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject p = items.optJSONObject(i); // bisa null
                    if (p != null) {
                        JSONObject body = new JSONObject().put("context_uri", p.getString("uri"));
                        player("PUT", "/me/player/play", body.toString());
                        return "Playlist: " + p.optString("name", q);
                    }
                }
            }
        } catch (Exception ignored) {
            // gagal cari playlist: lanjut cari sebagai lagu
        }
        return playQuery(q);
    }
}
