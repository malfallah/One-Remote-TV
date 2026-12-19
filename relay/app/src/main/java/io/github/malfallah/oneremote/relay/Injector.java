package io.github.malfallah.oneremote.relay;

import android.content.ComponentName;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Runs on the TV, not the Chromecast: TvLink pushes this APK to the TV and starts this class with app_process from
 * an adb shell, so it runs as the shell user, which may inject key events. Reads "d <keycode>" / "u <keycode>" lines
 * on stdin and presses those keys on the TV. Prints "s 1" while the TV shows the Chromecast (the Live TV app in front
 * on the Chromecast's HDMI input) and "s 0" otherwise, and "p 1" / "p 0" for the TV's screen on or off, on every
 * change and once a second as a heartbeat. "n <digits>" types a channel number into Live TV. (The favourite channels
 * are read by a separate, short-lived process, Channels.main: TCL's library froze this one for seconds.)
 *
 * Usage: CLASSPATH=keyrelay.apk app_process / io.github.malfallah.oneremote.relay.Injector <live tv package> <chromecast input id>
 */
public final class Injector {

    /** Held keys repeat like a real remote: the first repeat after this long, then one every REPEAT_MS. */
    private static final long REPEAT_DELAY_MS = 400;
    private static final long REPEAT_MS = 50;
    /** Volume repeats slower, about like the TV's own remote: 50 ms ran from quiet to loud in two seconds. */
    private static final long VOLUME_REPEAT_MS = 100;
    /** A held key whose release never arrives (a dropped link) lets go by itself: volume at 6 s, others at 10 s. */
    private static final long VOLUME_HOLD_MAX_MS = 6000;
    private static final long HOLD_MAX_MS = 10000;

    private static Object inputManager;
    private static Method inject;
    private static Method getProp;
    private static Object taskManager;
    private static Method getTasks;

    private static Object powerManager;
    private static Method isInteractive;

    private static int heldKey = -1;
    private static long heldDown;
    private static int heldRepeats;

    public static void main(String[] args) throws Exception {
        String liveTvPackage = args[0];
        String chromecastInput = args[1];
        Class<?> im = Class.forName("android.hardware.input.InputManager");
        inputManager = im.getMethod("getInstance").invoke(null);
        inject = im.getMethod("injectInputEvent", InputEvent.class, int.class);
        getProp = Class.forName("android.os.SystemProperties").getMethod("get", String.class);
        try {
            taskManager = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
            getTasks = taskManager.getClass().getMethod("getTasks", int.class);
        } catch (ReflectiveOperationException e) {
            System.err.println("getTasks unavailable, using dumpsys: " + e);
        }

        try {
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, "power");
            powerManager = Class.forName("android.os.IPowerManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
            isInteractive = powerManager.getClass().getMethod("isInteractive");
        } catch (ReflectiveOperationException e) {
            System.err.println("screen state unavailable: " + e);
        }

        Thread state = new Thread(() -> {
            String last = null;
            long lastSent = 0;
            while (true) {
                String now = (onChromecast(liveTvPackage, chromecastInput) ? "s 1" : "s 0") + "\n" + (screenOn() ? "p 1" : "p 0");
                if (!now.equals(last) || SystemClock.uptimeMillis() - lastSent >= 1000) {
                    synchronized (System.out) {
                        System.out.println(now);
                        System.out.flush();
                    }
                    last = now;
                    lastSent = SystemClock.uptimeMillis();
                }
                SystemClock.sleep(250);
            }
        });
        state.setDaemon(true);
        state.start();

        Thread repeat = new Thread(Injector::repeatLoop);
        repeat.setDaemon(true);
        repeat.start();

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        // stdin closes when the Chromecast drops the connection: exit, so no old injector is left running.
        while ((line = in.readLine()) != null) {
            String[] parts = line.trim().split(" ");
            if (parts.length == 2 && parts[0].equals("n") && parts[1].matches("\\d{1,4}")) {
                for (char digit : parts[1].toCharArray()) {
                    int key = KeyEvent.KEYCODE_0 + (digit - '0');
                    synchronized (Injector.class) {
                        down(key);
                        up(key);
                    }
                    SystemClock.sleep(150);
                }
                continue;
            }
            if (parts.length != 2) continue;
            int code;
            try {
                code = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (parts[0].equals("d")) down(code);
            else if (parts[0].equals("u")) up(code);
        }
        synchronized (Injector.class) {
            if (heldKey != -1) up(heldKey);
        }
    }

    private static synchronized void down(int code) {
        if (heldKey != -1) up(heldKey);
        heldKey = code;
        heldDown = SystemClock.uptimeMillis();
        heldRepeats = 0;
        send(heldDown, KeyEvent.ACTION_DOWN, code, 0, 0);
    }

    private static synchronized void up(int code) {
        if (code != heldKey) {
            long now = SystemClock.uptimeMillis();
            send(now, KeyEvent.ACTION_UP, code, 0, 0);
            return;
        }
        send(heldDown, KeyEvent.ACTION_UP, code, 0, 0);
        heldKey = -1;
    }

    private static void repeatLoop() {
        while (true) {
            SystemClock.sleep(REPEAT_MS);
            synchronized (Injector.class) {
                if (heldKey == -1) continue;
                long held = SystemClock.uptimeMillis() - heldDown;
                boolean volume = heldKey == KeyEvent.KEYCODE_VOLUME_UP || heldKey == KeyEvent.KEYCODE_VOLUME_DOWN;
                if (held > (volume ? VOLUME_HOLD_MAX_MS : HOLD_MAX_MS)) {
                    System.err.println("released key " + heldKey + " after " + held + " ms without its release");
                    up(heldKey);
                    continue;
                }
                if (held < REPEAT_DELAY_MS + heldRepeats * (volume ? VOLUME_REPEAT_MS : REPEAT_MS)) continue;
                heldRepeats++;
                send(heldDown, KeyEvent.ACTION_DOWN, heldKey, heldRepeats,
                        heldRepeats == 1 ? KeyEvent.FLAG_LONG_PRESS : 0);
            }
        }
    }

    private static void send(long downTime, int action, int code, int repeat, int flags) {
        KeyEvent event = new KeyEvent(downTime, SystemClock.uptimeMillis(), action, code, repeat, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, flags, InputDevice.SOURCE_KEYBOARD);
        try {
            inject.invoke(inputManager, event, 0);
        } catch (ReflectiveOperationException e) {
            System.err.println("inject failed: " + e);
        }
    }

    private static boolean screenOn() {
        if (isInteractive == null) return true;
        try {
            return (Boolean) isInteractive.invoke(powerManager);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private static boolean onChromecast(String liveTvPackage, String chromecastInput) {
        try {
            if (!chromecastInput.equals(getProp.invoke(null, "persist.sys.curInput"))) return false;
        } catch (ReflectiveOperationException e) {
            return false;
        }
        return liveTvPackage.equals(frontPackage());
    }

    private static String frontPackage() {
        if (getTasks != null) {
            try {
                List<?> tasks = (List<?>) getTasks.invoke(taskManager, 1);
                if (tasks != null && !tasks.isEmpty()) {
                    Object top = tasks.get(0).getClass().getField("topActivity").get(tasks.get(0));
                    if (top instanceof ComponentName) return ((ComponentName) top).getPackageName();
                }
                return null;
            } catch (ReflectiveOperationException | RuntimeException e) {
                System.err.println("getTasks failed, using dumpsys: " + e);
                getTasks = null;
            }
        }
        try {
            Process p = Runtime.getRuntime().exec(new String[] {"sh", "-c", "dumpsys activity activities | grep -m1 mResumedActivity"});
            String line = new BufferedReader(new InputStreamReader(p.getInputStream())).readLine();
            p.destroy();
            if (line == null) return null;
            // "mResumedActivity: ActivityRecord{2324a0b u0 com.tcl.tv/.TVActivity t827}"
            for (String word : line.split(" ")) {
                int slash = word.indexOf('/');
                if (slash > 0) return word.substring(0, slash);
            }
        } catch (java.io.IOException ignored) {
        }
        return null;
    }
}
