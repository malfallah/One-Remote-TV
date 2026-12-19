package io.github.malfallah.oneremote.relay;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Prayer alerts for Fajr, Dhuhr and Maghrib (the times prayed with Asr and Isha joined), from the Weather app's
 * PrayerProvider (Al Manar's times). Ten minutes before: a calm "prepare for wudu" card and a soft chime. At the time:
 * "time to pray" and the whole athan. Shown on whatever is on screen: this Chromecast's own overlay while
 * the TV shows the Chromecast, else the TV launcher's overlay. Nothing while the TV is off. Back ends it.
 */
final class PrayerAlerts {

    private static final String TAG = "KeyRelay";
    private static final Uri TIMES = Uri.parse("content://io.github.sumyabazar1.weather.prayer/today");
    /** The prayers that alert (setup.conf PRAYER_ALERT_TIMES; by default the three times prayed with Asr and Isha joined). */
    private static final String[] ALERTED = BuildConfig.PRAYER_ALERT_TIMES.split("\\s*,\\s*");
    private static final long PREPARE_MS = 10 * 60 * 1000L;
    /** A tick that comes late (a busy moment, a wake-up) still alerts within this much of the moment. */
    private static final long LATE_MS = 3 * 60 * 1000L;
    private static final long PREPARE_SHOWN_MS = 20 * 1000L;
    /** The card at the time stays while the whole athan plays (res/raw/athan_full.ogg), at least this long. */
    private static final long NOW_SHOWN_MIN_MS = 30 * 1000L;

    private final RelayService service;
    private final TvLink link;
    private final Handler handler;
    private final SharedPreferences done;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    /** Today's times, key to {Arabic name, "HH:mm"}; reread every 10 minutes and after midnight. */
    private volatile Map<String, String[]> times = new LinkedHashMap<>();
    private volatile String timesDate = "";
    private long timesReadAt;

    private View overlay;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    /** Where the alert showing now is: "cc" (here), "tv", or null. */
    private String showing;

    PrayerAlerts(RelayService service, TvLink link, Handler handler) {
        this.service = service;
        this.link = link;
        this.handler = handler;
        done = service.getSharedPreferences("prayer_alerts", Context.MODE_PRIVATE);
    }

    /** Called every 20 s on the main thread. */
    void tick() {
        String today = LocalDate.now().toString();
        if (!today.equals(timesDate) || SystemClock.elapsedRealtime() - timesReadAt > 10 * 60 * 1000L) {
            timesReadAt = SystemClock.elapsedRealtime();
            work.execute(() -> read(today));
        }
        if (!today.equals(timesDate)) return;
        long now = LocalTime.now().toSecondOfDay() * 1000L;
        for (String key : ALERTED) {
            String[] t = times.get(key);
            if (t == null) continue;
            String[] hm = t[1].split(":");
            long at = (Integer.parseInt(hm[0]) * 3600L + Integer.parseInt(hm[1]) * 60L) * 1000L;
            if (now >= at - PREPARE_MS && now < at - PREPARE_MS + LATE_MS) fire(today, key, t, false);
            else if (now >= at && now < at + LATE_MS) fire(today, key, t, true);
        }
    }

    private void read(String today) {
        Map<String, String[]> fresh = new LinkedHashMap<>();
        try (Cursor c = service.getContentResolver().query(TIMES, null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                if (c.getInt(c.getColumnIndexOrThrow("stale")) != 0) continue;
                fresh.put(c.getString(c.getColumnIndexOrThrow("key")),
                        new String[] {c.getString(c.getColumnIndexOrThrow("name")), c.getString(c.getColumnIndexOrThrow("time"))});
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "prayer times: " + e);
        }
        if (fresh.isEmpty()) return;
        handler.post(() -> {
            times = fresh;
            timesDate = today;
        });
    }

    private void fire(String today, String key, String[] t, boolean now) {
        String id = today + "/" + key + "/" + (now ? "now" : "prepare");
        if (done.getBoolean(id, false)) return;
        // The link down for a moment: try again at the next tick, still within the window.
        if (!link.connected()) return;
        done.edit().clear().putBoolean(id, true).apply();
        fireNow(id, t, now);
    }

    /** False when today's times could not be read by 03:00 (Al Manar unreachable, or its page changed). */
    boolean fresh() {
        return LocalDate.now().toString().equals(timesDate) || LocalTime.now().getHour() < 3;
    }

    private void fireNow(String id, String[] t, boolean now) {
        if (!link.tvScreenOn()) {
            Log.i(TAG, "prayer alert " + id + " skipped: TV off");
            return;
        }
        Log.i(TAG, "prayer alert " + id);
        stop();
        if (link.onChromecast()) {
            show(t[0], t[1], now);
            showing = "cc";
        } else {
            link.prayerAlert("kind=" + (now ? "now" : "prepare") + "&name=" + Uri.encode(t[0]) + "&time=" + Uri.encode(t[1]));
            showing = "tv";
            handler.postDelayed(() -> {
                if ("tv".equals(showing)) showing = null;
            }, now ? nowShownMs() : PREPARE_SHOWN_MS);
        }
    }

    /** A sample alert (Maghrib) right now, wherever it would show, for checking sound and card. */
    void test(boolean now) {
        String[] t = {"المغرب", "16:49"};
        fireNow(LocalDate.now() + "/test/" + SystemClock.elapsedRealtime(), t, now);
    }

    /** True while an alert shows (here or on the TV): Back then ends it rather than going anywhere. */
    boolean active() {
        return showing != null;
    }

    void stop() {
        if ("tv".equals(showing)) link.prayerAlert("kind=stop");
        handler.removeCallbacks(hide);
        hideOverlay();
        showing = null;
    }

    private final Runnable hide = this::stop;

    private void show(String name, String time, boolean now) {
        WindowManager wm = service.getSystemService(WindowManager.class);
        float dp = service.getResources().getDisplayMetrics().density;
        long shown = now ? nowShownMs() : PREPARE_SHOWN_MS;
        View card = PrayerCard.build(service, now, name, time, shown);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = (int) (44 * dp);
        try {
            wm.addView(card, lp);
            overlay = card;
        } catch (RuntimeException e) {
            Log.w(TAG, "prayer overlay: " + e);
        }
        play(now ? PrayerCard.adhan(service) : R.raw.prepare_chime);
        handler.postDelayed(hide, shown);
    }

    /** Plays over what is on, which lowers itself (transient focus, may duck) and comes back afterwards. */
    private long nowShownMs() {
        return Math.max(NOW_SHOWN_MIN_MS, PrayerCard.soundMs(service, PrayerCard.adhan(service)) + 3000);
    }

    private void play(int res) {
        AudioManager audio = service.getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build();
        audio.requestAudioFocus(focus);
        try {
            player = MediaPlayer.create(service, res, attrs, audio.generateAudioSessionId());
            if (player == null) return;
            player.setOnCompletionListener(p -> releasePlayer());
            player.start();
        } catch (RuntimeException e) {
            Log.w(TAG, "prayer sound: " + e);
            releasePlayer();
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (RuntimeException ignored) {
            }
            player.release();
            player = null;
        }
        if (focus != null) {
            service.getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
            focus = null;
        }
    }

    private void hideOverlay() {
        releasePlayer();
        if (overlay != null) {
            View card = overlay;
            overlay = null;
            PrayerCard.dismiss(card, () -> {
                try {
                    service.getSystemService(WindowManager.class).removeView(card);
                } catch (RuntimeException ignored) {
                }
            });
        }
    }

    void destroy() {
        stop();
        work.shutdownNow();
    }
}
