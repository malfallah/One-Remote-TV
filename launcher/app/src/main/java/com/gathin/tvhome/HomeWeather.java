package com.gathin.tvhome;

import android.app.Activity;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.view.View;
import android.widget.TextView;

/**
 * Local option home_weather_authority (config.xml): today's weather on Home, under the top buttons, read from a
 * weather app's provider (the Weather add-on's NowProvider). The launcher itself never goes online. Fades out with
 * the dock's big name while the grid below has focus.
 */
final class HomeWeather {

    private final Activity activity;
    private final Handler handler;
    private final View block;
    private final Uri uri;
    private final ContentObserver observer;
    /** The weather drawn over the wallpaper (WeatherEffects), if the layout has it. */
    private final WeatherEffects effects;
    private boolean suppressed;
    private boolean hasReading;

    HomeWeather(Activity activity, Handler handler, String authority) {
        this.activity = activity;
        this.handler = handler;
        block = activity.findViewById(R.id.homeWeather);
        effects = activity.findViewById(R.id.weatherEffects);
        uri = Uri.parse("content://" + authority + "/now");
        observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                update();
            }
        };
    }

    void start() {
        try {
            activity.getContentResolver().registerContentObserver(uri, false, observer);
        } catch (SecurityException ignored) {
        }
        if (effects != null) effects.start();
        update();
    }

    void stop() {
        activity.getContentResolver().unregisterContentObserver(observer);
        if (effects != null) effects.stop();
    }

    /** HomeStatus's card takes the weather's place while the TV link needs someone. */
    void setSuppressed(boolean suppress) {
        suppressed = suppress;
        block.setVisibility(hasReading && !suppress ? View.VISIBLE : View.GONE);
    }

    void fade(boolean show, boolean animate) {
        float target = show ? 1f : 0f;
        if (block.getAlpha() == target) return;
        block.animate().cancel();
        if (animate) block.animate().alpha(target).setDuration(show ? 260 : 160).start();
        else block.setAlpha(target);
    }

    /** Read off the UI thread, as the weather app may need starting (and may fetch first). */
    void update() {
        new Thread(() -> {
            String[] row = null;
            int code = -1;
            boolean day = true;
            try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    row = new String[] {c.getString(c.getColumnIndexOrThrow("temp")),
                            c.getString(c.getColumnIndexOrThrow("sky")), c.getString(c.getColumnIndexOrThrow("place"))};
                    int codeColumn = c.getColumnIndex("code");
                    int dayColumn = c.getColumnIndex("day");
                    if (codeColumn >= 0) code = c.getInt(codeColumn);
                    if (dayColumn >= 0) day = c.getInt(dayColumn) != 0;
                }
            } catch (RuntimeException ignored) {
                // Not installed, no city yet, or the app stopped: no weather.
            }
            String[] shown = row;
            String icon = code < 0 ? "" : icon(code, day);
            int weatherCode = code;
            handler.post(() -> {
                hasReading = shown != null;
                if (effects != null) effects.setWeather(shown == null ? -1 : weatherCode);
                block.setVisibility(shown == null || suppressed ? View.GONE : View.VISIBLE);
                if (shown == null) return;
                ((TextView) activity.findViewById(R.id.homeWeatherIcon)).setText(icon);
                ((TextView) activity.findViewById(R.id.homeWeatherTemp)).setText(shown[0]);
                ((TextView) activity.findViewById(R.id.homeWeatherSky)).setText(shown[1]);
                ((TextView) activity.findViewById(R.id.homeWeatherPlace)).setText(shown[2] == null ? "" : shown[2]);
            });
        }, "home-weather").start();
    }

    /** A colour emoji for a WMO weather code, the moon in place of the sun at night. */
    private static String icon(int code, boolean day) {
        if (code == 0) return day ? "☀️" : "🌙";                // sun / crescent moon
        if (code == 1) return day ? "⛅" : "🌙";                      // sun behind cloud / moon
        if (code == 2) return day ? "⛅" : "☁️";                     // sun behind cloud / cloud
        if (code == 3) return "☁️";                                     // cloud
        if (code == 45 || code == 48) return "🌫️";                 // fog
        if (code >= 51 && code <= 67) return "🌧️";                 // rain
        if (code >= 71 && code <= 77) return "❄️";                      // snowflake
        if (code >= 80 && code <= 82) return day ? "🌦️" : "🌧️"; // showers
        if (code == 85 || code == 86) return "🌨️";                 // snow cloud
        if (code >= 95) return "⛈️";                                    // thunder
        return "☁️";
    }
}
