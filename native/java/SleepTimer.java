package com.cal9630.musiksuara;

import android.content.Context;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Pengatur tidur: menjeda musik setelah beberapa menit. */
final class SleepTimer {
    private static final ScheduledExecutorService EXEC = Executors.newSingleThreadScheduledExecutor();
    private static ScheduledFuture<?> task;
    private static long fireAt = 0;

    private SleepTimer() {
    }

    static synchronized void set(Context ctx, int minutes) {
        cancel();
        if (minutes <= 0) return;
        final Context app = ctx.getApplicationContext();
        fireAt = System.currentTimeMillis() + minutes * 60_000L;
        task = EXEC.schedule(() -> {
            try {
                new SpotifyApi(app).pause();
            } catch (Exception ignored) {
            }
            synchronized (SleepTimer.class) {
                fireAt = 0;
            }
        }, minutes, TimeUnit.MINUTES);
    }

    static synchronized boolean cancel() {
        boolean was = task != null && !task.isDone();
        if (task != null) task.cancel(false);
        task = null;
        fireAt = 0;
        return was;
    }

    static synchronized int minutesLeft() {
        if (fireAt == 0) return 0;
        return (int) Math.max(1, (fireAt - System.currentTimeMillis() + 59_999L) / 60_000L);
    }
}
