package com.cal9630.musiksuara;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import androidx.core.app.NotificationCompat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Layanan latar belakang: mendengarkan terus lewat mikrofon (boleh layar mati),
 * dan hanya menjalankan perintah yang diawali kata pemicu (default "cal").
 */
public class VoiceService extends Service {
    public static volatile boolean running = false;

    static final String ACTION_STOP = "com.cal9630.musiksuara.STOP_VOICE";
    private static final String CHANNEL = "voice_listen";
    private static final int NOTIF_ID = 4711;
    private static final long AWAKE_MS = 8000L;

    private static final Set<String> FILLERS = new HashSet<>(
            Arrays.asList("halo", "hai", "hey", "hei", "hi", "ok", "oke", "okay"));

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Set<String> wakeSet = new HashSet<>();

    private SpeechRecognizer rec;
    private PowerManager.WakeLock wakeLock;
    private CommandRouter router;
    private String lang = "id-ID";
    private String wakeLabel = "cal";
    private long awakeUntil = 0L;

    private final Runnable startRunnable = this::startListen;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Mendengarkan perintah suara",
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        readConfig();
        Notification n = build("Ucapkan \"" + wakeLabel + "\" lalu perintahmu");
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }

        if (wakeLock == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "musiksuara:voice");
            wakeLock.acquire(6L * 60L * 60L * 1000L);
        }

        router = new CommandRouter(this);
        running = true;

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            notifyText("Pengenal suara tidak tersedia di HP ini");
            stopSelf();
            return START_NOT_STICKY;
        }
        main.removeCallbacks(startRunnable);
        main.post(startRunnable);
        return START_NOT_STICKY;
    }

    private void readConfig() {
        SpotifyApi api = new SpotifyApi(this);
        String l = api.pref("lang");
        if (!l.isEmpty()) lang = l;
        String w = api.pref("wakeWord").toLowerCase(Locale.ROOT).trim();
        if (w.isEmpty()) w = "cal";
        wakeLabel = w;
        wakeSet.clear();
        for (String part : w.split(",")) {
            String p = part.trim();
            if (!p.isEmpty()) wakeSet.add(p);
        }
        if (wakeSet.contains("cal")) {
            // pengenal suara sering menulis "Cal" sebagai kal/call
            wakeSet.add("kal");
            wakeSet.add("call");
        }
    }

    // ---------- Pengenalan suara ----------
    private void startListen() {
        if (!running) return;
        try {
            if (rec == null) {
                rec = SpeechRecognizer.createSpeechRecognizer(this);
                rec.setRecognitionListener(listener);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            rec.startListening(i);
        } catch (Exception e) {
            resetRecognizer();
            scheduleRestart(2000);
        }
    }

    private void scheduleRestart(long delayMs) {
        main.removeCallbacks(startRunnable);
        if (running) main.postDelayed(startRunnable, delayMs);
    }

    private void resetRecognizer() {
        if (rec != null) {
            try {
                rec.destroy();
            } catch (Exception ignored) {
            }
            rec = null;
        }
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override
        public void onReadyForSpeech(Bundle params) {
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }

        @Override
        public void onResults(Bundle results) {
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty()) onText(list.get(0));
            scheduleRestart(250);
        }

        @Override
        public void onError(int error) {
            if (!running) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                notifyText("Izin mikrofon dicabut. Layanan berhenti.");
                stopSelf();
                return;
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                resetRecognizer();
                scheduleRestart(1000);
                return;
            }
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                scheduleRestart(200);
                return;
            }
            scheduleRestart(1500);
        }
    };

    // ---------- Kata pemicu dan perintah ----------
    private String stripWake(String text) {
        String[] w = text.split("\\s+");
        int i = 0;
        while (i < w.length && i < 2 && FILLERS.contains(w[i])) i++;
        if (i < w.length && wakeSet.contains(w[i])) {
            StringBuilder sb = new StringBuilder();
            for (int k = i + 1; k < w.length; k++) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(w[k]);
            }
            return sb.toString();
        }
        return null;
    }

    private void onText(String raw) {
        final String text = raw.toLowerCase(Locale.ROOT).replaceAll("[.!?,]", "").trim();
        if (text.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();

        final String cmd;
        String rest = stripWake(text);
        if (rest != null) {
            if (rest.isEmpty()) {
                awakeUntil = now + AWAKE_MS;
                notifyText("Ya? Sebutkan perintahmu");
                return;
            }
            cmd = rest;
        } else if (now < awakeUntil) {
            cmd = text;
            awakeUntil = 0L;
        } else {
            return; // bukan untuk kita: abaikan
        }

        notifyText("Perintah: " + cmd);
        exec.execute(() -> {
            try {
                notifyText(router.handle(cmd, lang));
            } catch (Exception e) {
                String m = e.getMessage();
                notifyText("Gagal: " + (m == null ? e.getClass().getSimpleName() : m));
            }
        });
    }

    // ---------- Notifikasi ----------
    private Notification build(String text) {
        Intent stop = new Intent(this, VoiceService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Cal sedang mendengarkan")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, "Berhenti", stopPi);

        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (launch != null) {
            b.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE));
        }
        return b.build();
    }

    private void notifyText(String text) {
        try {
            getSystemService(NotificationManager.class).notify(NOTIF_ID, build(text));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        resetRecognizer();
        exec.shutdownNow();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }
}
