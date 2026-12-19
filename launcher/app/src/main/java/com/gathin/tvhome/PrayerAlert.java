package com.gathin.tvhome;

import android.content.Context;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Local: a prayer alert over whatever the TV shows (Live TV included), sent by the Chromecast's Remote Relay through
 * market://launch?id=<this>&action=prayer&kind=prepare|now|stop&name=..&time=.. (AppLaunchActivity).
 * "prepare" plays a soft chime, "now" the whole athan; what plays lowers itself meanwhile. The card goes
 * by itself, or with Back on the Chromecast remote (the relay sends kind=stop). Needs SYSTEM_ALERT_WINDOW, which
 * work/build-and-install.sh allows.
 */
final class PrayerAlert {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static View card;
    private static MediaPlayer player;
    private static AudioFocusRequest focus;
    private static Context app;
    private static final Runnable HIDE = PrayerAlert::stop;
    /** The card at the time stays while the whole athan plays (res/raw/athan_full.ogg), at least this long. */
    private static final long NOW_SHOWN_MIN_MS = 30 * 1000L;
    private static final long PREPARE_SHOWN_MS = 20 * 1000L;

    private PrayerAlert() {
    }

    static void show(Context context, boolean now, String name, String time) {
        stop();
        app = context.getApplicationContext();
        float dp = app.getResources().getDisplayMetrics().density;
        long shownMs = now ? Math.max(NOW_SHOWN_MIN_MS, PrayerCard.soundMs(app, PrayerCard.adhan(app)) + 3000) : PREPARE_SHOWN_MS;
        View box = PrayerCard.build(app, now, name, time, shownMs);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = (int) (44 * dp);
        try {
            app.getSystemService(WindowManager.class).addView(box, lp);
            card = box;
        } catch (RuntimeException e) {
            card = null;   // no overlay permission: the sound alone still alerts
        }
        play(now ? PrayerCard.adhan(app) : R.raw.prepare_chime);
        MAIN.postDelayed(HIDE, shownMs);
    }

    static void stop() {
        MAIN.removeCallbacks(HIDE);
        if (player != null) {
            try {
                player.stop();
            } catch (RuntimeException ignored) {
            }
            player.release();
            player = null;
        }
        if (focus != null && app != null) {
            app.getSystemService(AudioManager.class).abandonAudioFocusRequest(focus);
            focus = null;
        }
        if (card != null && app != null) {
            View gone = card;
            PrayerCard.dismiss(gone, () -> {
                try {
                    app.getSystemService(WindowManager.class).removeView(gone);
                } catch (RuntimeException ignored) {
                }
            });
        }
        card = null;
    }

    private static void play(int res) {
        AudioManager audio = app.getSystemService(AudioManager.class);
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build();
        audio.requestAudioFocus(focus);
        try {
            player = MediaPlayer.create(app, res, attrs, audio.generateAudioSessionId());
            if (player == null) return;
            player.setOnCompletionListener(p -> {
                p.release();
                if (player == p) player = null;
                if (focus != null) {
                    audio.abandonAudioFocusRequest(focus);
                    focus = null;
                }
            });
            player.start();
        } catch (RuntimeException e) {
            player = null;
        }
    }

}
