package io.github.sumyabazar1.weather;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/**
 * Local: the weather now for the Clean Your TV launcher's big_welcome line, at content://io.github.sumyabazar1.weather.now/now.
 * One row: temp ("18°"), sky ("Partly cloudy"), place (the chosen city), and for an icon the WMO code and day (1 or 0). Reads Open-Meteo again, inside the query,
 * when the last reading is older than {@link Forecast#REFRESH_MS} (or {@link Forecast#RETRY_MS} after a failure):
 * TCL's FreezeManager freezes a background app within a minute, so a fetch left running after the query never ends.
 * The launcher queries off its UI thread. Nothing runs unless the launcher asks.
 */
public final class NowProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://io.github.sumyabazar1.weather.now/now");
    private static final String[] COLUMNS = {"temp", "sky", "place", "code", "day"};

    private long failedAt;

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Until a city is picked, the one in default_place.xml (set by setup.sh), if any. */
    static void seedDefaultPlace(Context context) {
        SharedPreferences place = context.getSharedPreferences("place", Context.MODE_PRIVATE);
        String name = context.getString(R.string.default_place_name);
        if (place.contains("name") || name.isEmpty()) return;
        place.edit()
                .putString("name", name)
                .putLong("lat", Double.doubleToRawLongBits(Double.parseDouble(context.getString(R.string.default_place_lat))))
                .putLong("lon", Double.doubleToRawLongBits(Double.parseDouble(context.getString(R.string.default_place_lon))))
                .commit();
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        Context context = getContext();
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        if (context == null) return cursor;
        seedDefaultPlace(context);
        SharedPreferences place = context.getSharedPreferences("place", Context.MODE_PRIVATE);
        if (!place.contains("lat")) return cursor;
        double lat = Double.longBitsToDouble(place.getLong("lat", 0));
        double lon = Double.longBitsToDouble(place.getLong("lon", 0));
        String key = lat + "," + lon;
        SharedPreferences now = context.getSharedPreferences("now", Context.MODE_PRIVATE);
        long age = System.currentTimeMillis() - now.getLong("at", 0);
        boolean samePlace = key.equals(now.getString("key", ""));
        if ((!samePlace || age > Forecast.REFRESH_MS) && fetch(context, lat, lon, key)) samePlace = true;
        if (!samePlace) return cursor;
        SharedPreferences options = context.getSharedPreferences("options", Context.MODE_PRIVATE);
        boolean fahrenheit = options.getBoolean("fahrenheit",
                "f".equalsIgnoreCase(context.getString(R.string.temperature_unit).trim()));
        double tempC = Double.longBitsToDouble(now.getLong("tempC", 0));
        int code = now.getInt("code", 0);
        boolean day = now.getBoolean("day", true);
        cursor.addRow(new Object[] {Forecast.degrees(tempC, fahrenheit) + "°",
                context.getString(Forecast.sky(code, day)), place.getString("name", ""), code, day ? 1 : 0});
        return cursor;
    }

    /** One reading at a time; true when it was stored. */
    private synchronized boolean fetch(Context context, double lat, double lon, String key) {
        SharedPreferences now = context.getSharedPreferences("now", Context.MODE_PRIVATE);
        // Another query may have just read it while this one waited for the lock.
        if (key.equals(now.getString("key", "")) && System.currentTimeMillis() - now.getLong("at", 0) <= Forecast.REFRESH_MS) {
            return true;
        }
        if (System.currentTimeMillis() - failedAt < Forecast.RETRY_MS) return false;
        try {
            Forecast.Report r = Forecast.fetch(lat, lon, Forecast.MIN_DAYS);
            now.edit()
                    .putString("key", key)
                    .putLong("at", System.currentTimeMillis())
                    .putLong("tempC", Double.doubleToRawLongBits(r.tempC))
                    .putInt("code", r.code)
                    .putBoolean("day", r.day)
                    .commit();
            return true;
        } catch (Exception e) {
            failedAt = System.currentTimeMillis();
            return false;
        }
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
