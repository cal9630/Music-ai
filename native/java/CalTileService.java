package com.cal9630.musiksuara;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;

/** Tombol cepat di panel atas: sekali tekan, Cal langsung mendengarkan perintah. */
public class CalTileService extends TileService {
    @Override
    public void onClick() {
        try {
            Intent i = new Intent(this, VoiceService.class).setAction(VoiceService.ACTION_LISTEN);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        } catch (Exception ignored) {
        }
    }
}
