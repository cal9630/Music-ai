package com.cal9630.musiksuara;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

/** Jembatan antara halaman web dan layanan latar belakang. */
@CapacitorPlugin(
        name = "VoiceService",
        permissions = {
            @Permission(strings = { "android.permission.POST_NOTIFICATIONS" }, alias = "notifications"),
            @Permission(strings = { "android.permission.BLUETOOTH_CONNECT" }, alias = "btconnect")
        }
)
public class VoiceServicePlugin extends Plugin {

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(SpotifyApi.PREFS, Context.MODE_PRIVATE);
    }

    @PluginMethod
    public void requestNotificationPermission(PluginCall call) {
        if (Build.VERSION.SDK_INT < 33 || getPermissionState("notifications") == PermissionState.GRANTED) {
            call.resolve();
            return;
        }
        requestPermissionForAlias("notifications", call, "notifCallback");
    }

    @PermissionCallback
    private void notifCallback(PluginCall call) {
        call.resolve(); // ditolak pun tidak apa-apa: layanan tetap jalan
    }

    @PluginMethod
    public void start(PluginCall call) {
        Context ctx = getContext();
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            call.reject("Izin mikrofon belum diberikan");
            return;
        }
        long expiresAt = 0L;
        try {
            expiresAt = Long.parseLong(call.getString("expiresAt", "0"));
        } catch (Exception ignored) {
        }
        prefs().edit()
                .putString("clientId", call.getString("clientId", ""))
                .putString("accessToken", call.getString("accessToken", ""))
                .putString("refreshToken", call.getString("refreshToken", ""))
                .putLong("expiresAt", expiresAt)
                .putString("aiUrl", call.getString("aiUrl", ""))
                .putString("lang", call.getString("lang", "id-ID"))
                .putString("wakeWord", call.getString("wakeWord", "cal"))
                .putBoolean("lite", Boolean.TRUE.equals(call.getBoolean("lite", false)))
                .apply();
        try {
            ContextCompat.startForegroundService(ctx, new Intent(ctx, VoiceService.class));
            call.resolve();
        } catch (Exception e) {
            call.reject("Gagal memulai layanan: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stop(PluginCall call) {
        Context ctx = getContext();
        ctx.stopService(new Intent(ctx, VoiceService.class));
        call.resolve();
    }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("running", VoiceService.running);
        call.resolve(ret);
    }

    /** Token terbaru (layanan ikut memperbarui token), supaya halaman web tidak ketinggalan. */
    @PluginMethod
    public void getTokens(PluginCall call) {
        SharedPreferences p = prefs();
        JSObject ret = new JSObject();
        ret.put("accessToken", p.getString("accessToken", ""));
        ret.put("refreshToken", p.getString("refreshToken", ""));
        ret.put("expiresAt", String.valueOf(p.getLong("expiresAt", 0L)));
        call.resolve(ret);
    }

    @PluginMethod
    public void openBatterySettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject("Tidak bisa membuka pengaturan baterai");
        }
    }

    @PluginMethod
    public void getVolume(PluginCall call) {
        android.media.AudioManager am =
                (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        int max = Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        int cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        JSObject ret = new JSObject();
        ret.put("volume", Math.round(cur * 100f / max));
        ret.put("ding", prefs().getInt("dingVolume", 70));
        call.resolve(ret);
    }

    @PluginMethod
    public void setVolume(PluginCall call) {
        int v = Math.max(0, Math.min(100, call.getInt("volume", 50)));
        android.media.AudioManager am =
                (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(max * v / 100f), 0);
        call.resolve();
    }

    @PluginMethod
    public void setDingVolume(PluginCall call) {
        int v = Math.max(0, Math.min(100, call.getInt("volume", 70)));
        prefs().edit().putInt("dingVolume", v).apply();
        call.resolve();
    }

    @PluginMethod
    public void testDing(PluginCall call) {
        VoiceService.testDing(getContext());
        call.resolve();
    }

    /** Perangkat keluaran suara yang sedang dipakai: bluetooth, kabel, atau speaker HP. */
    @PluginMethod
    public void getRoute(PluginCall call) {
        String type = "speaker";
        String name = "Speaker HP";
        try {
            AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            AudioDeviceInfo[] devs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            AudioDeviceInfo bt = null;
            AudioDeviceInfo wired = null;
            for (AudioDeviceInfo d : devs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == 26 /* BLE_HEADSET */ || t == 27 /* BLE_SPEAKER */ || t == 30 /* BLE_BROADCAST */) {
                    if (bt == null || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) bt = d;
                } else if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == AudioDeviceInfo.TYPE_USB_DEVICE) {
                    wired = d;
                }
            }
            AudioDeviceInfo pick = bt != null ? bt : wired;
            if (pick != null) {
                type = bt != null ? "bluetooth" : "wired";
                CharSequence pn = pick.getProductName();
                String n = pn == null ? "" : pn.toString().trim();
                if (n.isEmpty() || n.equalsIgnoreCase(Build.MODEL)) n = bt != null ? "Bluetooth" : "Headset kabel";
                name = n;
            }
        } catch (Throwable ignored) {
            // tetap anggap speaker HP
        }
        JSObject ret = new JSObject();
        ret.put("type", type);
        ret.put("name", name);
        ret.put("gain", prefs().getInt("wakeGain", 3));
        call.resolve(ret);
    }

    /** Kepekaan Cal terhadap suara (penguat 1 sampai 6 kali). */
    @PluginMethod
    public void setWakeGain(PluginCall call) {
        int g = Math.max(1, Math.min(6, call.getInt("gain", 3)));
        prefs().edit().putInt("wakeGain", g).apply();
        call.resolve();
    }

    /** Menyalakan atau mematikan pemakaian mikrofon headset Bluetooth. */
    @PluginMethod
    public void setBtMic(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        prefs().edit().putBoolean("btMic", on).apply();
        if (on && Build.VERSION.SDK_INT >= 31 && getPermissionState("btconnect") != PermissionState.GRANTED) {
            requestPermissionForAlias("btconnect", call, "btCallback");
            return;
        }
        JSObject ret = new JSObject();
        ret.put("granted", true);
        call.resolve(ret);
    }

    @PermissionCallback
    private void btCallback(PluginCall call) {
        boolean ok = getPermissionState("btconnect") == PermissionState.GRANTED;
        if (!ok) prefs().edit().putBoolean("btMic", false).apply();
        JSObject ret = new JSObject();
        ret.put("granted", ok);
        call.resolve(ret);
    }

    @PluginMethod
    public void getMicStatus(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("status", VoiceService.micStatus);
        call.resolve(ret);
    }

    /** Pengatur tidur: minutes 0 membatalkan. */
    @PluginMethod
    public void setSleepTimer(PluginCall call) {
        int m = Math.max(0, Math.min(600, call.getInt("minutes", 0)));
        SleepTimer.set(getContext(), m);
        call.resolve();
    }

    /** Balasan suara untuk pesan penting (kesalahan dan konfirmasi). */
    @PluginMethod
    public void setSpeak(PluginCall call) {
        prefs().edit().putBoolean("speak", Boolean.TRUE.equals(call.getBoolean("on", true))).apply();
        call.resolve();
    }

    /** Membangunkan Spotify yang tertidur lewat tombol media Play. */
    @PluginMethod
    public void wakeSpotify(PluginCall call) {
        new SpotifyApi(getContext()).wakeSpotify();
        call.resolve();
    }

    /** Apakah aplikasi sudah dikecualikan dari penghematan baterai. */
    @PluginMethod
    public void batteryStatus(PluginCall call) {
        boolean ok = true;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            ok = pm.isIgnoringBatteryOptimizations(getContext().getPackageName());
        } catch (Throwable ignored) {
        }
        JSObject ret = new JSObject();
        ret.put("ignoring", ok);
        call.resolve(ret);
    }

    @PluginMethod
    public void getMicDebug(PluginCall call) {
        JSObject ret = new JSObject();
        ret.put("level", VoiceService.micLevel);
        ret.put("heard", VoiceService.heardText);
        ret.put("alive", System.currentTimeMillis() - VoiceService.loopAt < 3000);
        ret.put("status", VoiceService.micStatus);
        ret.put("gain", VoiceService.lastGain);
        ret.put("aec", VoiceService.aecStatus);
        call.resolve(ret);
    }

    /** Mode hemat baterai: matikan Mode Cal bila headset dicabut. */
    @PluginMethod
    public void setHeadsetOnly(PluginCall call) {
        prefs().edit().putBoolean("headsetOnly", Boolean.TRUE.equals(call.getBoolean("on", false))).apply();
        call.resolve();
    }

    /** Saat musik dijeda lewat headset, Cal langsung mendengarkan perintah tanpa kata panggil. */
    @PluginMethod
    public void setPauseListen(PluginCall call) {
        prefs().edit().putBoolean("pauseListen", Boolean.TRUE.equals(call.getBoolean("on", true))).apply();
        call.resolve();
    }

    /** Mode tombol saja: mikrofon tidak mendengarkan kata panggil, hanya setelah tombol ditekan. */
    @PluginMethod
    public void setButtonOnly(PluginCall call) {
        prefs().edit().putBoolean("buttonOnly", Boolean.TRUE.equals(call.getBoolean("on", false))).apply();
        call.resolve();
    }
}
