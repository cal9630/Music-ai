package com.cal9630.musiksuara;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.ToneGenerator;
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
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import androidx.core.app.NotificationCompat;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

/**
 * Layanan latar belakang.
 *
 * Mode utama: mikrofon dibaca terus (AudioRecord) oleh pendeteksi kata pemicu offline (Vosk).
 * Cara ini tidak meminta audio focus dan tidak memicu bunyi "tit", jadi musik tidak terganggu.
 * Begitu kata pemicu terdengar: musik diredam, terdengar "ting", lalu pengenal suara Android
 * dipakai SEKALI untuk menangkap perintah, kemudian kembali menunggu kata pemicu.
 *
 * Mode cadangan (kalau model gagal dimuat): pengenal suara Android berjalan terus-menerus.
 */
public class VoiceService extends Service {
    public static volatile boolean running = false;

    static final String ACTION_STOP = "com.cal9630.musiksuara.STOP_VOICE";
    static final String ACTION_LISTEN = "com.cal9630.musiksuara.LISTEN_NOW";
    private static final String CHANNEL = "voice_listen";
    private static final int NOTIF_ID = 4711;
    private static final long AWAKE_MS = 8000L;
    private static final long COMMAND_TIMEOUT_MS = 9000L;
    private static final int SAMPLE_RATE = 16000;
    private static final String MODEL_ASSET_DIR = "model";
    private static final String MODEL_DIR_NAME = "vosk-model-small-en-us-0.15";

    private static final int ST_STOPPED = 0;
    private static final int ST_WAKE = 1;
    private static final int ST_COMMAND = 2;
    private static final int ST_LEGACY = 3;

    private static final Set<String> FILLERS = new HashSet<>(
            Arrays.asList("halo", "hai", "hey", "hei", "hi", "ok", "oke", "okay"));

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Set<String> wakeSet = new HashSet<>();

    private volatile int state = ST_STOPPED;
    private volatile boolean wakeStop = false;
    private volatile boolean forceListen = false;
    private volatile boolean wakeFailed = false;
    private volatile boolean restartWake = false;
    private boolean scoOn = false;
    private volatile boolean btBroken = false;
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private AudioFocusRequest ttsFocus;
    /** Status mikrofon untuk ditampilkan di halaman: phone, bt, atau bt_failed. */
    static volatile String micStatus = "phone";
    // Data diagnosa untuk halaman Profil
    static volatile int micLevel = 0;
    static volatile String heardText = "";
    static volatile long loopAt = 0;
    static volatile int lastGain = 1;
    static volatile String aecStatus = "belum dicek";
    private boolean legacy = false;

    private Thread wakeThread;
    private Model voskModel;
    private SpeechRecognizer rec;
    private AudioFocusRequest focusReq;
    private PowerManager.WakeLock wakeLock;
    private CommandRouter router;
    private String lang = "id-ID";
    private String wakeLabel = "cal";
    private long awakeUntil = 0L;

    private final Runnable legacyStart = this::startLegacyListen;
    private final Runnable beginRecognizer = this::beginCommandRecognizer;
    private final Runnable commandTimeout = () -> {
        if (state == ST_COMMAND) {
            try {
                if (rec != null) rec.cancel();
            } catch (Exception ignored) {
            }
            exec.execute(router::guardResume);
            backToWake();
        }
    };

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
        try {
            tts = new TextToSpeech(this, status -> {
                if (status != TextToSpeech.SUCCESS || tts == null) return;
                try {
                    tts.setLanguage(Locale.forLanguageTag(lang));
                    tts.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) { }
                        @Override public void onDone(String id) { releaseTtsFocus(); }
                        @Override public void onError(String id) { releaseTtsFocus(); }
                    });
                    ttsReady = true;
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void releaseTtsFocus() {
        try {
            if (Build.VERSION.SDK_INT >= 26 && ttsFocus != null) {
                getSystemService(AudioManager.class).abandonAudioFocusRequest(ttsFocus);
                ttsFocus = null;
            }
        } catch (Throwable ignored) {
        }
    }

    /** Pesan yang layak dibacakan: konfirmasi timer, suka, dan kesalahan. Pemutaran lagu tidak dibacakan. */
    private static String speakable(String r) {
        if (r == null) return null;
        String l = r.toLowerCase(Locale.ROOT);
        if (l.startsWith("musik berhenti") || l.startsWith("timer tidur")) return r;
        if (l.startsWith("disukai")) return "Lagu disukai";
        if (l.startsWith("belum paham") || l.startsWith("perintah belum dikenali")) return "Maaf, aku belum paham";
        if (l.startsWith("tidak ada lagu")) return "Tidak ada lagu yang sedang diputar";
        if (l.contains("tidak ditemukan")) return "Lagu tidak ditemukan";
        if (l.contains("izin perpustakaan")) return "Izin perpustakaan belum ada, masuk lagi di aplikasi";
        if (l.contains("versi ringan")) return "Versi ringan hanya bisa jeda, lanjut, berikutnya, sebelumnya, dan volume";
        if (l.startsWith("gagal")) return "Maaf, perintahnya gagal";
        return null;
    }

    private void speakResult(String result) {
        try {
            if (!getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("speak", true)) return;
            String say = speakable(result);
            if (say == null || !ttsReady || tts == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                ttsFocus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        .build();
                getSystemService(AudioManager.class).requestAudioFocus(ttsFocus);
            }
            tts.speak(say, TextToSpeech.QUEUE_FLUSH, null, "cal-reply");
        } catch (Throwable ignored) {
            releaseTtsFocus();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        readConfig();
        Notification n = build("Menyiapkan pendeteksi kata pemicu...");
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

        if (intent != null && ACTION_LISTEN.equals(intent.getAction()) && state == ST_WAKE) {
            forceListen = true; // tombol "Bicara": langsung dengarkan perintah
            return START_NOT_STICKY;
        }
        if (state != ST_STOPPED) return START_NOT_STICKY; // sudah berjalan: cukup perbarui konfigurasi

        if (wakeLock == null) {
            PowerManager pm = getSystemService(PowerManager.class);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "musiksuara:voice");
            wakeLock.acquire(6L * 60L * 60L * 1000L);
        }

        router = new CommandRouter(this);
        running = true;
        state = ST_WAKE;

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            notifyText("Pengenal suara tidak tersedia di HP ini");
            stopSelf();
            return START_NOT_STICKY;
        }

        new Thread(() -> {
            final boolean ok = initModel();
            main.post(() -> {
                if (!running) return;
                if (ok) {
                    startWakeLoop();
                } else {
                    legacy = true;
                    state = ST_LEGACY;
                    notifyText("Mode cadangan (model kata pemicu gagal dimuat). Ucapkan \"" + wakeLabel
                            + "\" lalu perintahmu.");
                    main.post(legacyStart);
                }
            });
        }, "vosk-init").start();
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
            wakeSet.add("carl");
            wakeSet.add("col");
            wakeSet.add("cole");
            wakeSet.add("kyle");
            wakeSet.add("kel");
            wakeSet.add("cull");
            wakeSet.add("cool");
        }
    }

    // ---------- Model kata pemicu ----------
    private boolean initModel() {
        try {
            if (voskModel != null) return true;
            File dir = new File(getFilesDir(), MODEL_DIR_NAME);
            File ready = new File(dir, ".ready");
            if (!ready.exists()) {
                main.post(() -> notifyText("Menyalin model kata pemicu (hanya sekali, sebentar)..."));
                deleteRecursive(dir);
                copyAssetDir(getAssets(), MODEL_ASSET_DIR, dir);
                new FileOutputStream(ready).close();
            }
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            voskModel = new Model(dir.getAbsolutePath());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }

    private static void copyAssetDir(AssetManager am, String src, File dst) throws IOException {
        String[] list = am.list(src);
        if (list != null && list.length > 0) {
            dst.mkdirs();
            for (String name : list) copyAssetDir(am, src + "/" + name, new File(dst, name));
            return;
        }
        File parent = dst.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream in = am.open(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (FileNotFoundException e) {
            dst.mkdirs(); // direktori kosong
        }
    }

    private String grammarJson() {
        JSONArray a = new JSONArray();
        for (String w : wakeSet) a.put(w);
        a.put("[unk]");
        return a.toString();
    }

    private boolean hasWake(String text) {
        for (String t : text.split("\\s+")) {
            if (wakeSet.contains(t)) return true;
        }
        return false;
    }

    // ---------- Mode utama: menunggu kata pemicu ----------
    // ---------- Dengarkan perintah saat musik dijeda lewat headset ----------
    private long activeSince = 0, inactiveSince = 0, lastPauseListen = 0;

    private final Runnable pauseWatch = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try {
                boolean on = getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("pauseListen", true)
                        || getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("buttonOnly", false);
                if (on && state == ST_WAKE) {
                    AudioManager am = getSystemService(AudioManager.class);
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (am.isMusicActive()) {
                        if (activeSince == 0) activeSince = now;
                        inactiveSince = 0;
                    } else if (activeSince != 0 && now - activeSince >= 3000) {
                        if (inactiveSince == 0) inactiveSince = now;
                        // musik berhenti stabil setengah detik: dianggap tombol headset ditekan
                        if (now - inactiveSince >= 500 && now - lastPauseListen > 4000) {
                            lastPauseListen = now;
                            activeSince = 0;
                            inactiveSince = 0;
                            forceListen = true; // keluar dari pendengar kata panggil, langsung dengarkan perintah
                        }
                    } else if (activeSince != 0 && now - activeSince < 3000) {
                        activeSince = 0; // jeda sangat singkat: abaikan
                    }
                } else {
                    // bukan saat menunggu kata panggil (misalnya Cal sedang menjalankan perintah): mulai dari awal
                    activeSince = 0;
                    inactiveSince = 0;
                }
            } catch (Throwable ignored) {
            }
            main.postDelayed(this, 150);
        }
    };
    private boolean pauseWatchStarted = false;

    private int noHeadsetTicks = 0;

    private boolean headsetPresent() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET || t == 26 || t == 27) return true;
            }
            return false;
        } catch (Throwable e) {
            return true; // bila tidak bisa dicek, jangan matikan
        }
    }

    private final Runnable keepAliveTick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (state == ST_WAKE) exec.execute(router::keepAlive);
            if (getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("headsetOnly", false)) {
                noHeadsetTicks = headsetPresent() ? 0 : noHeadsetTicks + 1;
                if (noHeadsetTicks >= 3) { // sekitar satu menit tanpa headset
                    notifyText("Headset dicabut, Mode Cal dimatikan untuk menghemat baterai.");
                    stopSelf();
                    return;
                }
            } else {
                noHeadsetTicks = 0;
            }
            main.postDelayed(this, 20000);
        }
    };
    private boolean keepAliveStarted = false;

    private void startWakeLoop() {
        if (!running || voskModel == null) return;
        if (!pauseWatchStarted) {
            pauseWatchStarted = true;
            main.postDelayed(pauseWatch, 1000);
        }
        if (!keepAliveStarted) {
            keepAliveStarted = true;
            main.postDelayed(keepAliveTick, 20000);
        }
        state = ST_WAKE;
        wakeStop = false;
        wakeFailed = false;
        notifyText("Ucapkan \"" + wakeLabel + "\", tunggu bunyi ting, lalu perintahmu");
        try {
            ensureRecognizer(); // siapkan pengenal suara lebih awal supaya perintah tidak menunggu
        } catch (Throwable ignored) {
        }
        final Model model = voskModel;
        wakeThread = new Thread(() -> runWakeLoop(model), "wake-loop");
        wakeThread.start();
    }

    // ---------- Mikrofon headset Bluetooth (opsional) ----------
    private boolean btMicWanted() {
        return getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("btMic", false);
    }

    /** Menyalakan atau mematikan jalur mikrofon headset Bluetooth sesuai pengaturan. */
    private void applyBtMic() {
        boolean want = btMicWanted() && !btBroken;
        try {
            AudioManager am = getSystemService(AudioManager.class);
            if (want && !scoOn) {
                if (Build.VERSION.SDK_INT >= 31) {
                    if (checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
                    for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) {
                        int t = d.getType();
                        if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == 26 /* BLE_HEADSET */) {
                            if (am.setCommunicationDevice(d)) scoOn = true;
                            break;
                        }
                    }
                } else if (am.isBluetoothScoAvailableOffCall()) {
                    am.startBluetoothSco();
                    am.setBluetoothScoOn(true);
                    scoOn = true;
                }
                if (scoOn) SystemClock.sleep(1200); // beri waktu jalur Bluetooth tersambung
            } else if (!want && scoOn) {
                releaseBtMic();
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseBtMic() {
        if (!scoOn) return;
        try {
            AudioManager am = getSystemService(AudioManager.class);
            if (Build.VERSION.SDK_INT >= 31) {
                am.clearCommunicationDevice();
            } else {
                am.setBluetoothScoOn(false);
                am.stopBluetoothSco();
            }
        } catch (Throwable ignored) {
        }
        scoOn = false;
    }

    private AudioDeviceInfo btInputDevice() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == 26 /* BLE_HEADSET */) return d;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void runWakeLoop(Model model) {
        AudioRecord ar = null;
        Recognizer rcg = null;
        boolean detected = false;
        try {
            applyBtMic();
            final boolean btWanted = btMicWanted() && !btBroken;
            micStatus = scoOn ? "bt" : (btBroken ? "bt_failed" : "phone");
            int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            int size = Math.max(min, SAMPLE_RATE * 2);
            ar = new AudioRecord(scoOn ? MediaRecorder.AudioSource.VOICE_COMMUNICATION : MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                ar.release();
                ar = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
            }
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("Mikrofon tidak bisa dibuka");
            }
            if (scoOn) {
                AudioDeviceInfo bi = btInputDevice();
                if (bi != null && Build.VERSION.SDK_INT >= 23) ar.setPreferredDevice(bi);
            }
            rcg = new Recognizer(model, (float) SAMPLE_RATE, grammarJson());
            // Peredam bising dan penguat otomatis bawaan HP, bila tersedia
            try {
                if (android.media.audiofx.NoiseSuppressor.isAvailable())
                    android.media.audiofx.NoiseSuppressor.create(ar.getAudioSessionId());
                if (android.media.audiofx.AutomaticGainControl.isAvailable())
                    android.media.audiofx.AutomaticGainControl.create(ar.getAudioSessionId());
                // Peredam gema: membuang suara yang sedang diputar HP dari tangkapan mikrofon
                aecStatus = "tidak tersedia";
                if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                    android.media.audiofx.AcousticEchoCanceler aec =
                            android.media.audiofx.AcousticEchoCanceler.create(ar.getAudioSessionId());
                    if (aec != null) {
                        aec.setEnabled(true);
                        aecStatus = aec.getEnabled() ? "aktif" : "gagal dinyalakan";
                    }
                }
            } catch (Throwable ignored) {
            }
            ar.startRecording();

            final int gain = getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getInt("wakeGain", 3);
            short[] buf = new short[2048];
            float effGain = gain;
            int hits = 0;           // deteksi kata panggil berturut-turut
            int voiceTicks = 0;     // sisa buffer sejak ada suara nyata (bukan derau yang dikuatkan)
            int tick = 0;
            int peak = 0;
            float env = 0f;   // puncak suara yang mengecil perlahan, dasar penguat otomatis
            float ag = 3f;    // penguat otomatis
            while (running && !wakeStop && !forceListen) {
                if (++tick % 40 == 0 && (btMicWanted() && !btBroken) != btWanted) {
                    restartWake = true; // pengaturan mikrofon Bluetooth berubah, mulai ulang pendengar
                    break;
                }
                if (getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getBoolean("buttonOnly", false)) {
                    // Mode tombol saja: tidak memproses suara sama sekali, tunggu tombol ditekan
                    micLevel = 0;
                    loopAt = System.currentTimeMillis();
                    try { Thread.sleep(120); } catch (InterruptedException ie) { break; }
                    continue;
                }
                int n = ar.read(buf, 0, buf.length);
                if (n < 0) throw new IllegalStateException("Mikrofon error " + n);
                if (n == 0) continue;
                if (scoOn && tick <= 50) {
                    for (int k = 0; k < n; k++) peak = Math.max(peak, Math.abs((int) buf[k]));
                    if (tick == 50 && peak < 30) {
                        // Headset tidak mengirim suara sama sekali: kembali ke mikrofon HP
                        btBroken = true;
                        micStatus = "bt_failed";
                        releaseBtMic();
                        restartWake = true;
                        break;
                    }
                }
                {
                    int pk = 0;
                    for (int k = 0; k < n; k++) pk = Math.max(pk, Math.abs((int) buf[k]));
                    // Tampilan diagnosa memakai skala desibel supaya suara pelan dan jauh tetap terlihat
                    double db = 20.0 * Math.log10(Math.max(pk, 1) / 32768.0);
                    micLevel = (int) Math.max(0, Math.min(100, (db + 70.0) / 70.0 * 100.0));
                    if (pk >= 60) voiceTicks = 10; else if (voiceTicks > 0) voiceTicks--;
                    loopAt = System.currentTimeMillis();
                    // Penguat otomatis: suara jauh dan pelan dinaikkan sampai batas aman, derau diam tidak ikut dinaikkan
                    env = Math.max(pk, env * 0.99f);
                    float want = env < 40f ? 3f : Math.max(1f, Math.min(25f, 9000f / env));
                    ag += (want - ag) * (want < ag ? 0.5f : 0.05f);
                    effGain = Math.max(1f, Math.min(25f, ag * gain / 3f));
                    lastGain = Math.round(effGain);
                }
                // Penguat suara sesuai pengaturan perangkat (dibatasi) supaya ucapan pelan tetap terdeteksi saat ada musik
                for (int k = 0; k < n; k++) {
                    int v = (int) (buf[k] * effGain);
                    buf[k] = (short) (v > 32767 ? 32767 : (v < -32768 ? -32768 : v));
                }
                String text;
                final boolean isFinal = rcg.acceptWaveForm(buf, n);
                if (isFinal) {
                    text = new JSONObject(rcg.getResult()).optString("text", "");
                } else {
                    text = new JSONObject(rcg.getPartialResult()).optString("partial", "");
                }
                if (!text.isEmpty()) heardText = text;
                if (!text.isEmpty() && hasWake(text)) {
                    hits++;
                    // Harus ada suara nyata, dan terdengar dua kali berturut-turut atau sudah final,
                    // supaya derau atau musik tidak memanggil Cal sendiri
                    if (voiceTicks > 0 && (hits >= 2 || isFinal)) {
                        detected = true;
                        break;
                    }
                } else {
                    hits = 0;
                }
            }
        } catch (Throwable t) {
            wakeFailed = true;
            final String m = String.valueOf(t.getMessage());
            main.post(() -> notifyText("Mikrofon bermasalah: " + m + ". Mencoba lagi..."));
        } finally {
            try {
                if (ar != null) {
                    if (ar.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) ar.stop();
                    ar.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (rcg != null) rcg.close();
            } catch (Throwable ignored) {
            }
        }

        final boolean det = detected;
        main.post(() -> {
            if (!running) return;
            if (det || forceListen) {
                forceListen = false;
                startCommandListen();
            } else if (restartWake) {
                restartWake = false;
                startWakeLoop();
            } else if (wakeFailed) {
                main.postDelayed(this::startWakeLoop, 3000);
            }
        });
    }

    // ---------- Menangkap perintah (sekali) ----------
    private void startCommandListen() {
        if (!running) return;
        state = ST_COMMAND;
        requestFocus();
        ding();
        exec.execute(() -> {
            try {
                router.warm();
            } catch (Throwable ignored) {
            }
        });
        notifyText("Mendengarkan perintah...");
        main.postDelayed(beginRecognizer, 60); // beri waktu "ting" selesai supaya tidak ikut terekam
    }

    private void beginCommandRecognizer() {
        if (!running || state != ST_COMMAND) return;
        try {
            ensureRecognizer();
            rec.startListening(recognizerIntent());
            main.removeCallbacks(commandTimeout);
            main.postDelayed(commandTimeout, COMMAND_TIMEOUT_MS);
        } catch (Exception e) {
            resetRecognizer();
            backToWake();
        }
    }

    private void backToWake() {
        main.removeCallbacks(commandTimeout);
        main.removeCallbacks(beginRecognizer);
        abandonFocus();
        if (!running) return;
        state = ST_WAKE;
        main.postDelayed(this::startWakeLoop, 200);
    }

    private final RecognitionListener commandListener = new RecognitionListener() {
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
            if (state != ST_COMMAND) return;
            ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (list != null && !list.isEmpty()) {
                String text = clean(list.get(0));
                String rest = stripWake(text);
                if (rest != null && !rest.isEmpty()) text = rest; // "cal putar ..." diucapkan ulang
                if (!text.isEmpty()) {
                    runCommand(text);
                } else {
                    exec.execute(router::guardResume);
                }
            } else {
                exec.execute(router::guardResume);
            }
            backToWake();
        }

        @Override
        public void onError(int error) {
            if (state != ST_COMMAND) return;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                notifyText("Izin mikrofon dicabut. Layanan berhenti.");
                stopSelf();
                return;
            }
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                resetRecognizer();
            }
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                notifyText("Tidak terdengar perintah. Ucapkan \"" + wakeLabel + "\" lagi.");
            }
            exec.execute(router::guardResume);
            backToWake();
        }
    };

    // ---------- Mode cadangan: pengenal suara terus-menerus ----------
    private void startLegacyListen() {
        if (!running || !legacy) return;
        try {
            ensureRecognizer();
            rec.startListening(recognizerIntent());
        } catch (Exception e) {
            resetRecognizer();
            scheduleLegacy(2000);
        }
    }

    private void scheduleLegacy(long delayMs) {
        main.removeCallbacks(legacyStart);
        if (running && legacy) main.postDelayed(legacyStart, delayMs);
    }

    private final RecognitionListener legacyListener = new RecognitionListener() {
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
            if (list != null && !list.isEmpty()) onLegacyText(list.get(0));
            scheduleLegacy(250);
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
                scheduleLegacy(1000);
                return;
            }
            if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                scheduleLegacy(200);
                return;
            }
            scheduleLegacy(1500);
        }
    };

    private void onLegacyText(String raw) {
        final String text = clean(raw);
        if (text.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        String rest = stripWake(text);
        final String cmd;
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
            return;
        }
        runCommand(cmd);
    }

    // ---------- Bersama ----------
    private static String clean(String raw) {
        return raw.toLowerCase(Locale.ROOT).replaceAll("[.!?,]", "").trim();
    }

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

    private void runCommand(final String cmd) {
        notifyText("Perintah: " + cmd);
        exec.execute(() -> {
            try {
                String res = router.handle(cmd, lang);
                notifyText(res);
                speakResult(res);
            } catch (Exception e) {
                String m = e.getMessage();
                String res = "Gagal: " + (m == null ? e.getClass().getSimpleName() : m);
                notifyText(res);
                speakResult(res);
            }
            router.guardResume();
        });
    }

    private void ensureRecognizer() {
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(this);
            rec.setRecognitionListener(legacy ? legacyListener : commandListener);
        }
    }

    private Intent recognizerIntent() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        // Akhiri rekaman lebih cepat setelah selesai bicara
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 750L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 550L);
        return i;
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

    private void requestFocus() {
        try {
            AudioManager am = getSystemService(AudioManager.class);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(change -> {
                    })
                    .build();
            am.requestAudioFocus(focusReq);
        } catch (Throwable ignored) {
        }
    }

    private void abandonFocus() {
        try {
            if (focusReq != null) {
                getSystemService(AudioManager.class).abandonAudioFocusRequest(focusReq);
                focusReq = null;
            }
        } catch (Throwable ignored) {
        }
    }

    static void testDing(android.content.Context c) {
        try {
            int vol = c.getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getInt("dingVolume", 70);
            if (vol <= 0) return;
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, Math.min(100, vol));
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 160);
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(tg::release, 500);
        } catch (Throwable ignored) {
        }
    }

    private void ding() {
        try {
            int vol = getSharedPreferences(SpotifyApi.PREFS, MODE_PRIVATE).getInt("dingVolume", 70);
            if (vol <= 0) return;
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, Math.min(100, vol));
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 160);
            main.postDelayed(tg::release, 500);
        } catch (Throwable ignored) {
        }
    }

    // ---------- Notifikasi ----------
    private Notification build(String text) {
        Intent stop = new Intent(this, VoiceService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Intent listen = new Intent(this, VoiceService.class).setAction(ACTION_LISTEN);
        PendingIntent listenPi = Build.VERSION.SDK_INT >= 26
                ? PendingIntent.getForegroundService(this, 2, listen,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                : PendingIntent.getService(this, 2, listen,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Cal sedang mendengarkan")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, "Bicara", listenPi)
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
        state = ST_STOPPED;
        wakeStop = true;
        main.removeCallbacksAndMessages(null);
        abandonFocus();
        resetRecognizer();
        exec.shutdownNow();

        boolean threadDone = true;
        if (wakeThread != null) {
            try {
                wakeThread.join(1000);
            } catch (InterruptedException ignored) {
            }
            threadDone = !wakeThread.isAlive();
        }
        if (voskModel != null && threadDone) {
            try {
                voskModel.close();
            } catch (Throwable ignored) {
            }
            voskModel = null;
        }
        releaseBtMic();
        releaseTtsFocus();
        try {
            if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        } catch (Throwable ignored) {
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }
}
