package io.github.malfallah.oneremote.relay;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;
import dadb.AdbKeyPair;
import dadb.AdbShellPacket;
import dadb.AdbShellStream;
import dadb.Dadb;
import java.io.File;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The Chromecast's connection to the TV: an ADB session over the network (the TV approves this Chromecast once),
 * the Injector running on the TV inside it, and the TV's last reported state. Reconnects on its own, and looks for
 * the TV on the local network when its address stops answering.
 */
final class TvLink {

    private static final String TAG = "KeyRelay";
    private static final int ADB_PORT = 5555;
    /** The TV app that shows the HDMI inputs, and the HDMI input the Chromecast is plugged into. */
    private static final String LIVE_TV_PACKAGE = BuildConfig.LIVE_TV_PACKAGE;
    private static final String CHROMECAST_INPUT = BuildConfig.STICK_INPUT;
    /** The Injector reports once a second; after this long without a word the TV counts as gone. */
    private static final long STALE_MS = 5000;

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    /** Slow side jobs on the TV (the favourites), so they never queue behind or in front of keys. */
    private final ExecutorService side = Executors.newSingleThreadExecutor();
    /** This APK's path on the TV, once pushed. */
    private volatile String apk;
    private volatile boolean running;
    private volatile Dadb dadb;
    private volatile AdbShellStream shell;
    private volatile boolean tvOnChromecast = true;
    private volatile long lastSeen;
    private volatile boolean everConnected;
    /** The TV's screen, from the Injector's "p" lines; true until it says otherwise. */
    private volatile boolean tvScreenOn = true;
    /** Since when the TV has not answered on the network at all (a timeout, not a refusal); 0 while it answers. */
    private volatile long unreachableSince;
    /** Since when the TV has refused the link (it answers, but no session comes up); 0 while it works. */
    private volatile long refusedSince;
    private long lastScan;
    /** Favourite channels being read from the Injector ("f" lines), and the last full list. */
    private long favouritesAskedAt;

    TvLink(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("tv", Context.MODE_PRIVATE);
    }

    /** True while the TV is connected and showing something other than the Chromecast: keys go to the TV. */
    boolean forwarding() {
        return shell != null && !tvOnChromecast && SystemClock.uptimeMillis() - lastSeen < STALE_MS;
    }

    boolean connected() {
        return shell != null && SystemClock.uptimeMillis() - lastSeen < STALE_MS;
    }

    /**
     * The Chromecast's Wi-Fi dozes while it has nothing to send, and then takes incoming data only every few seconds
     * (TV to Chromecast pings: 3.2 s on average, up to 10 s; with the Chromecast sending every 200 ms: 88 ms).
     * Google TV ignores Wi-Fi locks here, so while the TV is on this sends a few bytes to the Injector five times a
     * second ("k", which it ignores) to keep the radio awake for the TV's heartbeat and replies.
     */
    void keepRadioAwake(boolean keep) {
        keepRadio = keep;
    }

    private volatile boolean keepRadio;

    private void radioLoop() {
        while (running) {
            SystemClock.sleep(200);
            AdbShellStream s = shell;
            if (!keepRadio || s == null) continue;
            writer.execute(() -> {
                try {
                    s.write("k\n");
                } catch (IOException | RuntimeException ignored) {
                    // The session is going; the connection loop deals with it.
                }
            });
        }
    }

    /** True once a session has come up since this service started. */
    boolean everConnected() {
        return everConnected;
    }

    /** True while connected and the TV's screen is on. */
    boolean tvScreenOn() {
        return connected() && tvScreenOn;
    }

    /** How long the TV has been off the network (switched off, not just refusing ADB); 0 while it answers. */
    long unreachableFor() {
        long since = unreachableSince;
        return since == 0 ? 0 : SystemClock.elapsedRealtime() - since;
    }

    /** How long the TV has answered but refused the link (5 minutes of that is worth telling someone). */
    long refusedFor() {
        long since = refusedSince;
        return since == 0 ? 0 : SystemClock.elapsedRealtime() - since;
    }

    /** The favourite channels last read from the TV: "number	name" lines (name may be empty). */
    String favourites() {
        return prefs.getString("favourites", "");
    }

    /**
     * Reads the favourite channels in a separate, short-lived process on the TV (Channels.main), on its own thread:
     * loading TCL's library there takes seconds on this TV, and must not hold up keys or the heartbeat. At most every
     * 30 s when someone opens the Channels folder ({@code asked}), once a day otherwise.
     */
    void readFavourites(boolean asked) {
        String a = apk;
        long since = SystemClock.elapsedRealtime() - favouritesAskedAt;
        if (a == null || since < (asked ? 30000 : 24 * 60 * 60 * 1000L)) return;
        favouritesAskedAt = SystemClock.elapsedRealtime();
        String host = prefs.getString("host", BuildConfig.TV_HOST);
        side.execute(() -> {
            // Its own connection, opened for this and closed after: sharing the keys' connection could lock it.
            try (Dadb d = Dadb.create(host, ADB_PORT, keyPair(context), 3000, 30000)) {
                String out = d.shell("CLASSPATH=" + a + ":/product/framework/com.tcl.tvmanager.jar"
                        + " app_process / io.github.malfallah.oneremote.relay.Channels 2>/dev/null").getOutput();
                takeFavourites(out);
            } catch (Exception e) {
                Log.w(TAG, "favourites: " + e);
            }
        });
    }

    /** "f <number><TAB><name>" lines then "f end"; "f fail" keeps the last good list. */
    private void takeFavourites(String out) {
        StringBuilder list = new StringBuilder();
        boolean ended = false;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.equals("f fail")) return;
            if (line.equals("f end")) {
                ended = true;
                break;
            }
            if (line.startsWith("f ")) list.append(line.substring(2)).append("\n");
        }
        if (!ended) return;
        prefs.edit().putString("favourites", list.toString().trim()).apply();
        Log.i(TAG, "favourite channels: " + list.toString().trim().replace('\n', ','));
    }

    /** Types a channel number into Live TV (which must be in front by then). */
    void typeChannel(String digits) {
        AdbShellStream s = shell;
        if (s == null || !digits.matches("\\d{1,4}")) return;
        writer.execute(() -> {
            try {
                s.write("n " + digits + "\n");
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "channel failed: " + e);
            }
        });
    }

    /** A prayer alert on the TV (the TV launcher's overlay), or "stop" to end the one showing. */
    void prayerAlert(String query) {
        launch("id=com.gathin.tvhome&action=prayer&" + query);
    }

    /** The TV's media volume scale (STREAM_MUSIC on this TCL). */
    static final int TV_MAX_VOLUME = 100;

    /** True while the TV is reachable and shows the Chromecast's input. */
    boolean onChromecast() {
        return connected() && tvOnChromecast;
    }

    /** Diagnosis (temporary): the command on the shared connection right now, if any. */
    private volatile String inFlight = "nothing";

    /** The TV's media volume, or -1 when it cannot be read. Blocks: not on the main thread. */
    int tvVolume() {
        Dadb d = dadb;
        if (d == null) return -1;
        inFlight = "tvVolume since " + SystemClock.uptimeMillis();
        try {
            String out = d.shell("dumpsys audio | grep -A5 -- '- STREAM_MUSIC:' | grep -m1 streamVolume").getOutput();
            return Integer.parseInt(out.substring(out.indexOf(':') + 1).trim());
        } catch (Exception e) {
            Log.w(TAG, "TV volume: " + e);
            return -1;
        } finally {
            inFlight = "nothing";
        }
    }

    /** Blocks: not on the main thread. */
    void setTvVolume(int volume) {
        Dadb d = dadb;
        if (d == null) return;
        try {
            d.shell("cmd media_session volume --stream 3 --set " + volume);
        } catch (Exception e) {
            Log.w(TAG, "set TV volume: " + e);
        }
    }

    /** Through the TV launcher (AppLaunchActivity), which opens the tuner and puts back the volume from before HDMI 1. */
    void openLiveTv() {
        launch("id=" + LIVE_TV_PACKAGE);
    }

    /** The TV launcher's Input cycle (connected HDMI ports, then Home), as the TV's own Input button runs it. */
    void inputCycle() {
        launch("id=com.gathin.tvhome&action=input_cycle");
    }

    /** Back to the Chromecast's HDMI input, through the TV launcher (which also keeps its Input cycle in step). */
    void showChromecast() {
        launch("id=com.gathin.tvhome&action=input&input=" + android.net.Uri.encode(CHROMECAST_INPUT));
    }

    private void launch(String query) {
        Dadb d = dadb;
        if (d == null) return;
        writer.execute(() -> {
            try {
                inFlight = "launch " + query;
                d.shell("am start -a android.intent.action.VIEW -d 'market://launch?" + query + "'");
                inFlight = "nothing";
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "launch " + query + " failed: " + e);
            }
        });
    }

    /** One press and release, for a volume step from the media session. */
    void tap(int keyCode) {
        send(true, keyCode);
        send(false, keyCode);
    }

    void send(boolean down, int keyCode) {
        AdbShellStream s = shell;
        if (s == null) return;
        String line = (down ? "d " : "u ") + keyCode + "\n";
        writer.execute(() -> {
            try {
                s.write(line);
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "send failed: " + e);
                drop();
            }
        });
    }

    void start() {
        if (running) return;
        running = true;
        Thread loop = new Thread(this::connectLoop, "tv-link");
        loop.setDaemon(true);
        loop.start();
        Thread watchdog = new Thread(this::watchdog, "tv-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        Thread radio = new Thread(this::radioLoop, "tv-radio");
        radio.setDaemon(true);
        radio.start();
    }

    void stop() {
        running = false;
        drop();
        writer.shutdownNow();
        side.shutdownNow();
    }

    private void connectLoop() {
        int failures = 0;
        while (running) {
            String host = prefs.getString("host", BuildConfig.TV_HOST);
            if (host.isEmpty()) {
                // No address set up: find the TV on the network first.
                String found = scan();
                if (found == null) {
                    SystemClock.sleep(30000);
                    continue;
                }
                Log.i(TAG, "TV found at " + found);
                prefs.edit().putString("host", found).apply();
                host = found;
            }
            try {
                session(host);
                failures = 0;
            } catch (Exception e) {
                Log.w(TAG, "session with " + host + " ended: " + e);
                failures++;
                // No answer at all (rather than a refusal): the TV is off or away.
                boolean silent = e instanceof java.net.SocketTimeoutException || e instanceof java.net.NoRouteToHostException
                        || (e instanceof java.net.ConnectException && String.valueOf(e.getMessage()).contains("EHOSTUNREACH"));
                if (!silent) {
                    unreachableSince = 0;
                    if (refusedSince == 0) refusedSince = SystemClock.elapsedRealtime();
                } else {
                    refusedSince = 0;
                    if (unreachableSince == 0) unreachableSince = SystemClock.elapsedRealtime();
                }
            } finally {
                drop();
            }
            if (!running) return;
            // A switched-off TV fails every few seconds for hours: look for it elsewhere at most every 10 minutes.
            if (failures >= 3 && SystemClock.elapsedRealtime() - lastScan > 10 * 60 * 1000L) {
                lastScan = SystemClock.elapsedRealtime();
                String found = scan();
                if (found != null && !found.equals(host)) {
                    Log.i(TAG, "TV found at " + found);
                    prefs.edit().putString("host", found).apply();
                    failures = 0;
                    continue;
                }
            }
            SystemClock.sleep(Math.min(2000L * Math.max(failures, 1), 15000L));
        }
    }

    /** One ADB session: runs until the TV goes away. No read timeout, so a first approval on the TV can take its time. */
    private void session(String host) throws Exception {
        Dadb d = Dadb.create(host, ADB_PORT, keyPair(context), 3000, 0);
        dadb = d;
        String apk = ensureApk(d);
        this.apk = apk;
        // TCL's TV library on the classpath too, for the favourite channels (Channels); ignored where missing.
        AdbShellStream s = d.openShell("pkill -f '^keyrelay$'; CLASSPATH=" + apk
                + " exec app_process / --nice-name=keyrelay io.github.malfallah.oneremote.relay.Injector "
                + LIVE_TV_PACKAGE + " " + CHROMECAST_INPUT);
        shell = s;
        everConnected = true;
        unreachableSince = 0;
        refusedSince = 0;
        Log.i(TAG, "connected to " + host);
        // The TV drops an approval unused for 7 days too: a fresh session once a day keeps it (RawVolumeKeys.RENEW_MS).
        long renewAt = SystemClock.elapsedRealtime() + RawVolumeKeys.RENEW_MS;
        StringBuilder pending = new StringBuilder();
        long lastPacket = SystemClock.uptimeMillis();
        while (running) {
            AdbShellPacket packet = s.read();
            long gap = SystemClock.uptimeMillis() - lastPacket;
            lastPacket += gap;
            // Diagnosis (temporary): what else used this connection when the TV's heartbeat came late.
            if (gap > 2500) Log.w(TAG, "heartbeat late by " + gap + " ms; in flight: " + inFlight);
            if (packet instanceof AdbShellPacket.StdOut) {
                pending.append(new String(packet.getPayload(), StandardCharsets.UTF_8));
                int nl;
                while ((nl = pending.indexOf("\n")) >= 0) {
                    String line = pending.substring(0, nl).trim();
                    pending.delete(0, nl + 1);
                    if (line.startsWith("s ")) {
                        tvOnChromecast = line.equals("s 1");
                        lastSeen = SystemClock.uptimeMillis();
                    } else if (line.startsWith("p ")) {
                        tvScreenOn = !line.equals("p 0");
                    }
                }
            } else if (packet instanceof AdbShellPacket.StdError) {
                Log.w(TAG, "tv: " + new String(packet.getPayload(), StandardCharsets.UTF_8).trim());
            } else if (packet instanceof AdbShellPacket.Exit) {
                throw new IOException("injector exited");
            }
            if (SystemClock.elapsedRealtime() > renewAt) {
                Log.i(TAG, "renewing the TV's approval");
                return;
            }
        }
    }

    /** This APK on the TV, where app_process runs the Injector from it. Pushed again only after an update. */
    private String ensureApk(Dadb d) throws Exception {
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        File local = new File(context.getApplicationInfo().sourceDir);
        String remote = "/data/local/tmp/keyrelay-" + info.lastUpdateTime + ".apk";
        if (d.shell("ls " + remote).getExitCode() != 0) {
            d.shell("rm -f /data/local/tmp/keyrelay-*.apk");
            d.push(local, remote, 0100644, local.lastModified());
            Log.i(TAG, "pushed " + remote);
        }
        return remote;
    }

    /** This app's own ADB key, which the TV (and, for RawVolumeKeys, the Chromecast itself) approves once. */
    static AdbKeyPair keyPair(Context context) throws IOException {
        File priv = new File(context.getFilesDir(), "adbkey");
        File pub = new File(context.getFilesDir(), "adbkey.pub");
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub);
        return AdbKeyPair.read(priv, pub);
    }

    /** Closes the session from another thread, which also ends a read that is waiting on a dead connection. */
    private synchronized void drop() {
        shell = null;
        tvOnChromecast = true;
        tvScreenOn = true;
        lastSeen = 0;
        Dadb d = dadb;
        dadb = null;
        if (d != null) {
            try {
                d.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void watchdog() {
        while (running) {
            SystemClock.sleep(1000);
            long seen = lastSeen;
            if (shell != null && seen != 0 && SystemClock.uptimeMillis() - seen > STALE_MS * 2) {
                Log.w(TAG, "TV stopped answering");
                drop();
            }
        }
    }

    /** The TV on this network: a host with ADB open that has approved this Chromecast and has the TV's input. */
    private String scan() {
        String self = localAddress();
        if (self == null) return null;
        String prefix = self.substring(0, self.lastIndexOf('.') + 1);
        List<String> open = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(32);
        for (int i = 1; i < 255; i++) {
            String host = prefix + i;
            if (host.equals(self)) continue;
            pool.execute(() -> {
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(host, ADB_PORT), 400);
                    open.add(host);
                } catch (IOException ignored) {
                }
            });
        }
        pool.shutdown();
        try {
            pool.awaitTermination(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            return null;
        }
        for (String host : new ArrayList<>(open)) {
            try (Dadb d = Dadb.create(host, ADB_PORT, keyPair(context), 1000, 3000)) {
                if (d.shell("getprop persist.sys.curInput").getOutput().trim().length() > 0) return host;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static String localAddress() {
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) return addr.getHostAddress();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }
}
