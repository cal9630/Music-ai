package com.cal9630.musiksuara;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
            @Permission(strings = { "android.permission.POST_NOTIFICATIONS" }, alias = "notifications")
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
}
