package io.github.malfallah.oneremote.relay;

import android.accessibilityservice.AccessibilityService;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SparseBooleanArray;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs on the Chromecast. While the TV shows anything other than the Chromecast (Live TV, the TV's Home, an app on
 * the TV), the remote's navigation buttons and volume are taken from the Chromecast and pressed on the TV instead.
 * Input and the Netflix button (Live TV) go to the TV from every screen. Without a TV connection every key goes to
 * the Chromecast as usual.
 */
public class RelayService extends AccessibilityService {

    private static final String TAG = "KeyRelay";

    private static final int[] RELAYED = {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
    };
    /** The Netflix button (HID usage 0x0c0078) arrives as Linux KEY_UNKNOWN; it opens Live TV on the TV instead. */
    private static final int LIVE_TV_SCANCODE = 240;

    /** The running service, for the Live TV tile (LiveTvActivity); null while it is off. */
    static volatile RelayService running;

    private TvLink link;
    /** Keys whose press went to the TV: their release goes there too, even if the TV changed input meanwhile. */
    private final SparseBooleanArray toTv = new SparseBooleanArray();

    /**
     * Volume Up/Down never reach an accessibility service, or a media session, on the Chromecast: Google TV's window
     * manager hands them straight to its own media volume. RawVolumeKeys reads them from the remote itself, and they
     * are pressed on the TV (the Injector repeats a held one), on every input: the TV's volume is the only volume
     * (see onVolumeKey).
     */
    private RawVolumeKeys volumeKeys;
    private AudioManager audio;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService volumeWork = Executors.newSingleThreadExecutor();
    /** Power: the Chromecast sleeps when the TV goes off (its remote's Power is IR to the TV, and CEC is off), and
     *  wakes when the TV comes back. Only a sleep this service caused is undone by it. */
    private boolean tvWasOn;
    private boolean sleptByUs;
    private long lastWake;
    private boolean wasConnected;
    private PrayerAlerts prayer;
    private long nextPrayerTick;

    /**
     * Held while the TV is on and shows something other than the Chromecast: keys pressed then go to the TV, which
     * Google TV doesn't count as use, so after its sleep timer (15 minutes here) it slept, pausing this service and
     * dropping the TV link mid-programme. The Chromecast isn't on screen meanwhile, so staying awake shows nothing;
     * back on the Chromecast its own screensaver and sleep work as before.
     */
    private PowerManager.WakeLock awakeForTv;
    /** Held while the TV is on at all: the processor keeps running even when the Chromecast's own screen sleeps on its
     *  input (screensaver, then sleep), so this service and the TV link never pause. */
    private PowerManager.WakeLock runningForTv;

    /**
     * With the TV on, the Chromecast's Wi-Fi must not doze: in power save it fetched incoming data only every few
     * seconds (pings from the TV took up to 7 s, 10% lost), so the TV's heartbeat came late and the link kept dropping.
     * Low-latency and high-performance Wi-Fi locks switch power save off while held.
     */
    private android.net.wifi.WifiManager.WifiLock wifiFast;
    private android.net.wifi.WifiManager.WifiLock wifiHighPerf;

    @SuppressWarnings("deprecation")
    private void holdRunning(boolean hold) {
        if (runningForTv == null) {
            runningForTv = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "keyrelay:tv-on");
            runningForTv.setReferenceCounted(false);
            android.net.wifi.WifiManager wifi = getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
            wifiFast = wifi.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "keyrelay:tv-link");
            wifiFast.setReferenceCounted(false);
            wifiHighPerf = wifi.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "keyrelay:tv-link-hp");
            wifiHighPerf.setReferenceCounted(false);
        }
        link.keepRadioAwake(hold);
        if (hold && !runningForTv.isHeld()) {
            runningForTv.acquire();
            wifiFast.acquire();
            wifiHighPerf.acquire();
            Log.i(TAG, "TV on: Chromecast kept running, Wi-Fi power save off");
        } else if (!hold && runningForTv.isHeld()) {
            runningForTv.release();
            if (wifiFast.isHeld()) wifiFast.release();
            if (wifiHighPerf.isHeld()) wifiHighPerf.release();
            Log.i(TAG, "TV off: Chromecast may rest");
        }
    }

    private void holdAwake(boolean hold) {
        if (awakeForTv == null) {
            awakeForTv = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "keyrelay:tv-in-use");
            awakeForTv.setReferenceCounted(false);
        }
        if (hold && !awakeForTv.isHeld()) {
            awakeForTv.acquire();
            Log.i(TAG, "TV in use: keeping the Chromecast awake");
        } else if (!hold && awakeForTv.isHeld()) {
            awakeForTv.release();
            Log.i(TAG, "Chromecast may sleep again");
        }
    }

    private void watchPower() {
        boolean connected = link.connected();
        boolean screen = link.tvScreenOn();
        // A short gap in the link keeps the current state; only a TV seen on, off its Chromecast input, holds.
        if (connected) {
            holdAwake(screen && !link.onChromecast());
            holdRunning(screen);
        } else if (link.unreachableFor() == 0 && link.everConnected()) {
            holdRunning(true);   // the TV answers on the network: keep Wi-Fi awake so the link can come back
        } else if (link.unreachableFor() > 120000) {
            holdAwake(false);
            holdRunning(false);
        }
        if (connected && !wasConnected) link.readFavourites(false);
        wasConnected = connected;
        boolean awake = getSystemService(PowerManager.class).isInteractive();
        if (sleptByUs && awake) sleptByUs = false;
        if (connected && screen) {
            tvWasOn = true;
            // Until the Chromecast is really awake: its own ADB may still be coming up after the sleep.
            if (sleptByUs && SystemClock.elapsedRealtime() - lastWake > 5000) {
                lastWake = SystemClock.elapsedRealtime();
                Log.i(TAG, "TV on: waking the Chromecast");
                volumeWork.execute(() -> volumeKeys.shell("input keyevent WAKEUP"));
            }
        } else if (tvWasOn && ((connected && !screen) || (!connected && link.unreachableFor() > 120000))) {
            // Screen off (said by the TV), or no answer at all for two minutes: a short network hiccup is not "off".
            // The TV's screen went off, or the TV left the network (switched off before it could say so).
            tvWasOn = false;
            if (awake && BuildConfig.POWER_FOLLOW) {
                Log.i(TAG, "TV off: the Chromecast goes to sleep");
                sleptByUs = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
            }
        }
    }

    private final Runnable watchInput = new Runnable() {
        @Override
        public void run() {
            watchPower();
            if (BuildConfig.PRAYER_ALERTS && SystemClock.elapsedRealtime() >= nextPrayerTick) {
                nextPrayerTick = SystemClock.elapsedRealtime() + 20000;
                prayer.tick();
            }
            handler.postDelayed(this, 250);
        }
    };

    /**
     * Google TV takes one volume step per press and never repeats a held key (its window manager hands volume to the
     * audio service before key repeat happens). On the Chromecast's own screen a held key steps the Chromecast's
     * volume here instead, after the usual pause; capped, so a release that never arrives cannot run the volume away.
     */
    private static final long VOLUME_HOLD_DELAY_MS = 220;   // just past a tap (0.13-0.19 s measured on this remote)
    private static final long VOLUME_REPEAT_MS = 120;
    private static final int VOLUME_REPEAT_MAX = 30;
    private int heldVolumeKey;
    private int volumeRepeats;
    private final Runnable volumeRepeat = new Runnable() {
        @Override
        public void run() {
            if (heldVolumeKey == 0 || volumeRepeats++ >= VOLUME_REPEAT_MAX) {
                heldVolumeKey = 0;
                return;
            }
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            int next = heldVolumeKey == KeyEvent.KEYCODE_VOLUME_UP ? Math.min(max, now + 1) : Math.max(0, now - 1);
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, next, AudioManager.FLAG_SHOW_UI);
            } catch (SecurityException ignored) {
            }
            handler.postDelayed(this, VOLUME_REPEAT_MS);
        }
    };

    /** A volume key from RawVolumeKeys, on the main thread. */
    /**
     * Since 2026-12 the Chromecast sends its sound over HDMI at fixed full volume (its own volume reads 25/25 and does
     * nothing), so the TV's volume is the only volume: Volume Up/Down go to the TV on every input whenever it is
     * linked. (Carrying volume between the two read that 25/25 and set the TV to 100 on every switch.) Only with the
     * TV unreachable does the Chromecast's own volume, and its hold repeat below, still apply.
     */
    private void onVolumeKey(int code, boolean down) {
        if (link == null) return;
        if (down) {
            boolean forward = link.connected();
            toTv.put(code, forward);
            if (forward) {
                link.send(true, code);
            } else {
                heldVolumeKey = code;
                volumeRepeats = 0;
                handler.removeCallbacks(volumeRepeat);
                handler.postDelayed(volumeRepeat, VOLUME_HOLD_DELAY_MS);
            }
        } else {
            if (code == heldVolumeKey) {
                heldVolumeKey = 0;
                handler.removeCallbacks(volumeRepeat);
            }
            if (toTv.get(code)) {
                toTv.delete(code);
                link.send(false, code);
            }
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (link == null) {
            link = new TvLink(this);
            link.start();
        }
        running = this;
        if (audio == null) {
            audio = getSystemService(AudioManager.class);
            prayer = new PrayerAlerts(this, link, handler);
            handler.post(watchInput);
            volumeKeys = new RawVolumeKeys(this, (code, down) -> handler.post(() -> onVolumeKey(code, down)));
            volumeKeys.start();
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        // Verbose only (adb shell setprop log.tag.KeyRelay VERBOSE): per-key lines pushed the useful ones out of logcat.
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, "key " + code + " scan " + event.getScanCode());
        }
        if (link == null) return false;
        // Live TV from any screen, the Chromecast's included; with the TV unreachable the button stays Netflix.
        if (BuildConfig.LIVE_TV_BUTTON && event.getScanCode() == LIVE_TV_SCANCODE && link.connected()) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) link.openLiveTv();
            return true;
        }
        // Input also reaches only the Chromecast (Bluetooth), from any screen: the TV launcher runs its input cycle.
        if (code == KeyEvent.KEYCODE_TV_INPUT && link.connected()) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) link.inputCycle();
            return true;
        }
        // Home never goes to the TV: off the Chromecast it brings the TV back to the Chromecast, and the Chromecast
        // opens its own Home as usual. The TV's Home is reached with Input only.
        // A prayer alert showing (here or on the TV): Back ends it.
        if (code == KeyEvent.KEYCODE_BACK && prayer != null && prayer.active()) {
            if (event.getAction() == KeyEvent.ACTION_UP) prayer.stop();
            return true;
        }
        if (code == KeyEvent.KEYCODE_HOME) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && link.forwarding()) {
                link.showChromecast();
            }
            return false;
        }
        if (!relayed(code)) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            // The Injector makes its own repeats on the TV while the key is held.
            if (event.getRepeatCount() > 0) return toTv.get(code);
            // Mute belongs with volume: the TV's, on every input (the Chromecast's own sound is fixed at full).
            boolean forward = code == KeyEvent.KEYCODE_VOLUME_MUTE ? link.connected() : link.forwarding();
            toTv.put(code, forward);
            if (forward) link.send(true, code);
            return forward;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean forward = toTv.get(code);
            toTv.delete(code);
            if (forward) link.send(false, code);
            return forward;
        }
        return false;
    }

    /** StatusProvider's test_alert: a sample prayer alert now ("prepare" or "now"). */
    void testPrayerAlert(boolean now) {
        handler.post(() -> prayer.test(now));
    }

    void refreshFavourites() {
        if (link != null) link.readFavourites(true);
    }

    String favourites() {
        return link == null ? "" : link.favourites();
    }

    /** A favourite channel: Live TV first, then its number once the tuner is up. False when the TV is unreachable. */
    boolean tuneChannel(String digits) {
        TvLink l = link;
        if (l == null || !l.connected()) return false;
        l.openLiveTv();
        // Typed once Live TV is in front, so the digits reach the tuner and nothing else.
        handler.postDelayed(() -> {
            if (l.connected() && !l.onChromecast()) l.typeChannel(digits);
        }, 2500);
        return true;
    }

    /** For StatusProvider: {tv, screen, volume, problem, checked}. problem is empty while all is well. */
    String[] status() {
        return new String[] {link.connected() ? "1" : "0", link.tvScreenOn() ? "1" : "0",
                volumeKeys.downFor() == 0 ? "1" : "0", problem(), String.valueOf(System.currentTimeMillis())};
    }

    /**
     * The self-check: the first thing that needs someone, in a few words, or "". Each part waits out its normal
     * gaps (a reboot, the TV switching off) before it counts as a problem.
     */
    private String problem() {
        if (volumeKeys.notApproved) return "Approval needed on the stick (see docs/troubleshooting.md)";
        boolean awake = getSystemService(PowerManager.class).isInteractive();
        if (awake && link.refusedFor() > 300000) {
            return "TV refuses the remote link: accept its Allow debugging prompt";
        }
        if (volumeKeys.downFor() > 120000) return "Volume buttons can't be read: restart the Chromecast";
        if (prayer != null && !prayer.fresh()) return "Prayer times not updated today (Al Manar unreachable?)";
        String services = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (services == null || !services.contains("com.gathin.tvhome/")) return "Home button helper is off (Settings > Accessibility)";
        StatFs fs = new StatFs(getFilesDir().getAbsolutePath());
        if (fs.getAvailableBytes() < 500L * 1024 * 1024) return "Chromecast storage almost full: clear app caches";
        return "";
    }

    private static boolean uptimeOver(long ms) {
        return SystemClock.elapsedRealtime() > ms;
    }

    /** The Live TV tile: false when the TV can't be reached. */
    boolean openLiveTv() {
        if (link == null || !link.connected()) return false;
        link.openLiveTv();
        return true;
    }

    private static boolean relayed(int code) {
        for (int k : RELAYED) if (k == code) return true;
        return false;
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        handler.removeCallbacks(watchInput);
        handler.removeCallbacks(volumeRepeat);
        if (awakeForTv != null && awakeForTv.isHeld()) awakeForTv.release();
        if (runningForTv != null && runningForTv.isHeld()) runningForTv.release();
        if (wifiFast != null && wifiFast.isHeld()) wifiFast.release();
        if (wifiHighPerf != null && wifiHighPerf.isHeld()) wifiHighPerf.release();
        if (prayer != null) prayer.destroy();
        volumeWork.shutdownNow();
        if (volumeKeys != null) volumeKeys.stop();
        volumeKeys = null;
        if (link != null) link.stop();
        link = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public void onInterrupt() {
    }
}
