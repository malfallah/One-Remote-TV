package io.github.malfallah.oneremote.relay;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import dadb.AdbShellPacket;
import dadb.AdbShellStream;
import dadb.Dadb;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;

/**
 * The remote's Volume Up/Down as they happen, read with getevent through the Chromecast's own ADB (localhost; the
 * Chromecast approves this app once). Only reads: the Chromecast still handles the keys itself as before. A restart
 * closes that port; WirelessAdb opens it again.
 */
final class RawVolumeKeys {

    interface Listener {
        void onKey(int keyCode, boolean down);
    }

    private static final String TAG = "KeyRelay";
    /** Android drops an ADB approval after 7 days unused: reconnecting daily keeps this app's approval fresh. */
    static final long RENEW_MS = 24 * 60 * 60 * 1000L;

    private final Context context;
    private final Listener listener;
    private volatile boolean running;
    private volatile Dadb dadb;
    /** Since when getevent has not been read (0 while it is); and whether the last reopen found no approval. */
    private volatile long downSince = SystemClock.elapsedRealtime();
    volatile boolean notApproved;

    RawVolumeKeys(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    void start() {
        running = true;
        Thread t = new Thread(this::loop, "raw-volume");
        t.setDaemon(true);
        t.start();
    }

    /** How long the volume buttons have not been read; 0 while they are. */
    long downFor() {
        long since = downSince;
        return since == 0 ? 0 : SystemClock.elapsedRealtime() - since;
    }

    /** One shell command on the Chromecast itself (e.g. waking it); false when its ADB is not open. Blocks. */
    boolean shell(String command) {
        Dadb d = dadb;
        if (d == null) return false;
        try {
            d.shell(command);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "shell " + command + ": " + e);
            return false;
        }
    }

    void stop() {
        running = false;
        close();
    }

    private void loop() {
        long lastReopen = -1;
        long reopenEvery = 30000;
        while (running) {
            try {
                read();
            } catch (ConnectException e) {
                // Port 5555 refused: the Chromecast restarted. At once, then at most every half minute.
                Log.w(TAG, "volume keys: " + e);
                if (lastReopen < 0 || SystemClock.uptimeMillis() - lastReopen > reopenEvery) {
                    lastReopen = SystemClock.uptimeMillis();
                    // Approval lost: only someone at the Chromecast can fix that, so retry rarely meanwhile.
                    WirelessAdb.Result r = WirelessAdb.reopenPort(context);
                    notApproved = r == WirelessAdb.Result.NOT_APPROVED;
                    reopenEvery = r == WirelessAdb.Result.NOT_APPROVED ? 10 * 60000 : 30000;
                    if (r == WirelessAdb.Result.OPENED) SystemClock.sleep(2000);
                }
            } catch (Exception e) {
                Log.w(TAG, "volume keys: " + e);
            } finally {
                close();
            }
            if (running) SystemClock.sleep(3000);
        }
    }

    private void read() throws Exception {
        Dadb d = Dadb.create("127.0.0.1", 5555, TvLink.keyPair(context), 3000, 0);
        dadb = d;
        // A pty, so getevent writes each line as it happens instead of filling a buffer first.
        AdbShellStream s = new AdbShellStream(d.open("shell,v2,pty:getevent -ql"));
        Log.i(TAG, "reading volume keys");
        downSince = 0;
        notApproved = false;
        // Real time, sleep included: the 7-day expiry counts that too.
        long renewAt = SystemClock.elapsedRealtime() + RENEW_MS;
        Thread renew = new Thread(() -> {
            while (dadb == d && SystemClock.elapsedRealtime() < renewAt) SystemClock.sleep(60000);
            if (dadb == d) {
                Log.i(TAG, "renewing the Chromecast's approval");
                close(d);
            }
        }, "raw-volume-renew");
        renew.setDaemon(true);
        renew.start();
        StringBuilder pending = new StringBuilder();
        while (running) {
            AdbShellPacket packet = s.read();
            if (packet instanceof AdbShellPacket.Exit) return;
            if (!(packet instanceof AdbShellPacket.StdOut)) continue;
            pending.append(new String(packet.getPayload(), StandardCharsets.UTF_8));
            int nl;
            while ((nl = pending.indexOf("\n")) >= 0) {
                String line = pending.substring(0, nl).trim();
                pending.delete(0, nl + 1);
                // "/dev/input/event5: EV_KEY       KEY_VOLUMEUP         DOWN"
                int code = line.contains("KEY_VOLUMEUP") ? KeyEvent.KEYCODE_VOLUME_UP
                        : line.contains("KEY_VOLUMEDOWN") ? KeyEvent.KEYCODE_VOLUME_DOWN : 0;
                if (code == 0) continue;
                if (line.endsWith(" DOWN")) listener.onKey(code, true);
                else if (line.endsWith(" UP")) listener.onKey(code, false);
            }
        }
    }

    private void close() {
        close(dadb);
    }

    /** Closes this session only: never a newer one that replaced it meanwhile. */
    private synchronized void close(Dadb d) {
        if (d == null || dadb != d) return;
        dadb = null;
        if (downSince == 0) downSince = SystemClock.elapsedRealtime();
        try {
            d.close();
        } catch (Exception ignored) {
        }
    }
}
