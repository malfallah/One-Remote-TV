package io.github.malfallah.oneremote.relay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Runs on the TV inside the Injector: the favourite channels marked in TCL's Live TV, read with TCL's own TV library
 * (/product/framework/com.tcl.tvmanager.jar, on the Injector's CLASSPATH). Prints "f <number>\t<name>" per channel,
 * then "f end"; just "f end" when the library is missing or refuses.
 */
public final class Channels {

    private Channels() {
    }

    /** Run on its own by TvLink (app_process), so loading TCL's library never stalls the Injector's keys. */
    public static void main(String[] args) {
        printFavourites();
        System.exit(0);
    }

    static synchronized void printFavourites() {
        StringBuilder out = new StringBuilder();
        try {
            Class<?> mgrClass = Class.forName("com.tcl.tvmanager.TTvChannelManager");
            Object mgr = mgrClass.getMethod("getInstance", Context.class).invoke(null, context());
            Class<?> type = Class.forName("com.tcl.tvmanager.vo.EnTCLChanelListType");
            Method list = mgrClass.getMethod("getChannelList", type);
            List<?> favourites = (List<?>) list.invoke(mgr, type.getField("EN_CHANNEL_FAVORITES").get(null));
            // The favourites list, or else every channel with its favourite mark (firmware differ in which works).
            boolean filter = favourites == null || favourites.isEmpty();
            List<?> channels = filter ? (List<?>) list.invoke(mgr, type.getField("EN_CHANNEL_ALL").get(null)) : favourites;
            if (channels != null) {
                for (Object c : channels) {
                    Class<?> cc = c.getClass();   // com.tcl.tvmanager.vo.ProgramInfo
                    if (filter && !(Boolean) cc.getField("isFavorite").get(c)) continue;
                    Object name = cc.getField("programName").get(c);
                    out.append("f ").append(cc.getField("number").get(c)).append('\t')
                            .append(name == null ? "" : name.toString().replace('\n', ' ').replace('\t', ' ').trim())
                            .append('\n');
                }
            }
        } catch (Throwable e) {
            System.err.println("favourites unavailable: " + e);
            out.setLength(0);
            out.append("f fail\n");
        }
        out.append("f end");
        synchronized (System.out) {
            System.out.println(out);
            System.out.flush();
        }
    }

    private static Context context;

    private static synchronized Context context() throws ReflectiveOperationException {
        if (context == null) {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("systemMain").invoke(null);
            Method sys = at.getMethod("getSystemContext");
            // TCL's channel proxy registers a receiver, which a shell process may not: it does without one here.
            context = new ContextWrapper((Context) sys.invoke(thread)) {
                @Override
                public Intent registerReceiver(BroadcastReceiver r, IntentFilter f) {
                    return null;
                }

                @Override
                public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, int flags) {
                    return null;
                }

                @Override
                public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, String p, Handler h) {
                    return null;
                }

                @Override
                public Intent registerReceiver(BroadcastReceiver r, IntentFilter f, String p, Handler h, int flags) {
                    return null;
                }

                @Override
                public Context getApplicationContext() {
                    return this;
                }
            };
        }
        return context;
    }
}
