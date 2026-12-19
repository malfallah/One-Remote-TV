package io.github.malfallah.oneremote.relay;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * What the Chromecast's Home and the Channels folder read from the relay:
 * <ul>
 * <li>content://io.github.malfallah.oneremote.relay.status/status: one row, the link's health and the self-check's verdict
 * (problem is empty when all is well; see RelayService.problem).</li>
 * <li>.../channels: the TV's favourite channels (number, name as the TV has it, possibly empty).</li>
 * <li>call("tune", digits): Live TV on the TV, then that channel number typed in. call("refresh"): read the
 * favourites from the TV again.</li>
 * </ul>
 */
public class StatusProvider extends ContentProvider {

    static final String PERMISSION = "io.github.malfallah.oneremote.relay.permission.CONTROL";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        RelayService relay = RelayService.running;
        if ("/channels".equals(uri.getPath())) {
            MatrixCursor c = new MatrixCursor(new String[] {"number", "name"});
            String list = relay == null ? "" : relay.favourites();
            for (String line : list.split("\n")) {
                // "number<TAB>name", or just the number when the TV has no name for it.
                int tab = line.indexOf('\t');
                String number = (tab < 0 ? line : line.substring(0, tab)).trim();
                if (!number.matches("\\d{1,4}")) continue;
                c.addRow(new Object[] {number, tab < 0 ? "" : line.substring(tab + 1).trim()});
            }
            return c;
        }
        MatrixCursor c = new MatrixCursor(new String[] {"running", "tv", "screen", "volume", "problem", "checked"});
        if (relay == null) {
            c.addRow(new Object[] {0, 0, 0, 0, "Remote Relay is off", 0});
        } else {
            String[] s = relay.status();
            c.addRow(new Object[] {1, s[0], s[1], s[2], s[3], s[4]});
        }
        return c;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        // Switching channels, rereading the TV and test alerts: only for apps signed like this one (Channels, Home).
        if (android.os.Binder.getCallingUid() != 2000 /* adb shell, for tests */
                && getContext().checkCallingPermission(PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return out;
        }
        RelayService relay = RelayService.running;
        if ("tune".equals(method) && arg != null && arg.matches("\\d{1,4}") && relay != null) {
            out.putBoolean("ok", relay.tuneChannel(arg));
        }
        if ("refresh".equals(method) && relay != null) relay.refreshFavourites();
        if ("test_alert".equals(method) && relay != null) relay.testPrayerAlert("now".equals(arg));
        return out;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
