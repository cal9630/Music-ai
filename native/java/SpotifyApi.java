package com.cal9630.musiksuara;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pemanggil Spotify Web API dari sisi native, supaya perintah suara tetap jalan
 * saat layar mati (WebView bisa dijeda Android di latar belakang).
 * Token disalin dari halaman web lewat VoiceServicePlugin dan diperbarui di sini.
 */
public class SpotifyApi {
    public static final String PREFS = "voice_prefs";
    private final SharedPreferences sp;

    public static class Resp {
        public int code;
        public String body = "";
    }

    public SpotifyApi(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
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
        String t = token();
        Resp r = request(method, "https://api.spotify.com/v1" + path, json, "application/json", t, null);
        if (r.code == 401) {
            sp.edit().putLong("expiresAt", 0L).apply();
            t = token();
            r = request(method, "https://api.spotify.com/v1" + path, json, "application/json", t, null);
        }
        return r;
    }

    private void ensureDevice() throws Exception {
        Resp r = api("GET", "/me/player/devices", null);
        if (r.code >= 400) throw new Exception(errorMsg(r));
        JSONArray devices = new JSONObject(r.body).optJSONArray("devices");
        if (devices == null || devices.length() == 0) {
            throw new Exception("Buka aplikasi Spotify dulu, lalu coba lagi.");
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
    public void resume() throws Exception {
        player("PUT", "/me/player/play", null);
    }

    public void pause() throws Exception {
        player("PUT", "/me/player/pause", null);
    }

    public void next() throws Exception {
        player("POST", "/me/player/next", null);
    }

    public void prev() throws Exception {
        player("POST", "/me/player/previous", null);
    }

    public void volume(int n) throws Exception {
        player("PUT", "/me/player/volume?volume_percent=" + Math.max(0, Math.min(100, n)), null);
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

    public String playQuery(String q) throws Exception {
        JSONObject t = firstTrack(q);
        JSONObject body = new JSONObject().put("uris", new JSONArray().put(t.getString("uri")));
        player("PUT", "/me/player/play", body.toString());
        return label(t);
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
