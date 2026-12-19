package io.github.sumyabazar1.weather;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local addition: today's prayer times and Hijri date, from Al Manar (almanar.com.lb/salat, Beirut; the default) or
 * calculated on the device for the chosen city (prayer_source "calculated", PrayerCalc), for the
 * launchers on the TV and the Chromecast, which stay offline themselves. content://...weather.prayer/today has one
 * row per time (key, name in Arabic, "HH:mm") and the Hijri date on every row. Read once a day, and kept: when the
 * page can't be read, the last good day stays (marked stale) rather than nothing.
 */
public class PrayerProvider extends ContentProvider {

    static final String URL_SALAT = "https://almanar.com.lb/salat/";
    private static final String[] COLUMNS = {"key", "name", "time", "hijri", "date", "stale"};
    /** The page's labels, in its order, and the key each one gets. */
    static final String[][] TIMES = {
            {"imsak", "الإمساك", "الامساك"},
            {"fajr", "الصبح", "صلاة الصبح"},
            {"sunrise", "الشروق", "الشروق"},
            {"dhuhr", "الظهر", "الظهر"},
            {"asr", "العصر", "العصر"},
            {"maghrib", "المغرب", "المغرب"},
            {"isha", "العشاء", "العشاء"},
            {"midnight", "منتصف الليل", "منتصف الليل"},
    };
    private static final long RETRY_MS = 30 * 60 * 1000L;
    private static long failedAt;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        Context context = getContext();
        if (context == null) return cursor;
        SharedPreferences day = context.getSharedPreferences("prayer", Context.MODE_PRIVATE);
        String today = LocalDate.now().toString();
        if (!today.equals(day.getString("date", ""))) fetch(context, today);
        if (!day.contains("date")) return cursor;
        int stale = today.equals(day.getString("date", "")) ? 0 : 1;
        for (String[] t : TIMES) {
            String time = day.getString(t[0], null);
            if (time != null) {
                cursor.addRow(new Object[] {t[0], t[1], time, day.getString("hijri", ""), day.getString("date", ""), stale});
            }
        }
        return cursor;
    }

    /** One reading at a time; keeps the last good day when this one fails. */
    private static synchronized void fetch(Context context, String today) {
        SharedPreferences day = context.getSharedPreferences("prayer", Context.MODE_PRIVATE);
        if (today.equals(day.getString("date", ""))) return;
        if (System.currentTimeMillis() - failedAt < RETRY_MS) return;
        // prayer_source "calculated": on the device, for the chosen city, with prayer_method (PrayerCalc).
        if ("calculated".equals(context.getString(R.string.prayer_source).trim())) {
            SharedPreferences place = context.getSharedPreferences("place", Context.MODE_PRIVATE);
            if (!place.contains("lat")) return;
            double lat = Double.longBitsToDouble(place.getLong("lat", 0));
            double lon = Double.longBitsToDouble(place.getLong("lon", 0));
            int offset;
            try {
                offset = Integer.parseInt(context.getString(R.string.hijri_offset).trim());
            } catch (NumberFormatException e) {
                offset = 0;
            }
            LocalDate date = LocalDate.now();
            SharedPreferences.Editor e = day.edit().clear().putString("date", today)
                    .putString("hijri", PrayerCalc.hijri(date, offset));
            for (Map.Entry<String, String> t : PrayerCalc.times(date, lat, lon,
                    context.getString(R.string.prayer_method).trim()).entrySet()) {
                e.putString(t.getKey(), t.getValue());
            }
            e.commit();
            return;
        }
        try {
            Parsed p = parse(download(URL_SALAT));
            // The page can be a cached copy of yesterday: only take it when its day of the month is today's.
            if (p.dayOfMonth != LocalDate.now().getDayOfMonth()) throw new IOException("page is for day " + p.dayOfMonth);
            SharedPreferences.Editor e = day.edit().clear().putString("date", today).putString("hijri", p.hijri);
            for (Map.Entry<String, String> t : p.times.entrySet()) e.putString(t.getKey(), t.getValue());
            e.commit();
        } catch (Exception e) {
            failedAt = System.currentTimeMillis();
        }
    }

    static final class Parsed {
        final Map<String, String> times = new LinkedHashMap<>();
        String hijri = "";
        int dayOfMonth = -1;
    }

    private static final Pattern TIME = Pattern.compile(
            "<div class=\"pray-title\">\\s*([^<]+?)\\s*<time>\\s*(\\d{1,2}):(\\d{2})\\s*</time>");
    private static final Pattern TOP = Pattern.compile(
            "<div class=\"pray-title-top\">.*?<date>\\s*(\\d{1,2})[^<]*</date>\\s*<date>\\s*([^<]+?)\\s*</date>",
            Pattern.DOTALL);

    /** The day box of almanar.com.lb/salat. Throws unless all eight times are there and in order. */
    static Parsed parse(String html) throws IOException {
        Parsed p = new Parsed();
        Matcher m = TIME.matcher(html);
        while (m.find()) {
            String label = m.group(1).trim();
            for (String[] t : TIMES) {
                if (label.equals(t[2]) || label.equals(t[1])) {
                    p.times.putIfAbsent(t[0], String.format(java.util.Locale.ROOT, "%02d:%s", Integer.parseInt(m.group(2)), m.group(3)));
                }
            }
        }
        Matcher top = TOP.matcher(html);
        if (top.find()) {
            p.dayOfMonth = Integer.parseInt(top.group(1));
            p.hijri = top.group(2);
        }
        if (p.times.size() != TIMES.length) throw new IOException("found " + p.times.size() + " of " + TIMES.length + " times");
        // Imsak to Isha rise through the day (midnight may fall after 00:00).
        int last = -1;
        for (int i = 0; i < TIMES.length - 1; i++) {
            String[] hm = p.times.get(TIMES[i][0]).split(":");
            int minutes = Integer.parseInt(hm[0]) * 60 + Integer.parseInt(hm[1]);
            if (minutes <= last) throw new IOException("times out of order at " + TIMES[i][0]);
            last = minutes;
        }
        if (p.hijri.isEmpty() || p.dayOfMonth < 1) throw new IOException("no date on the page");
        return p;
    }

    private static String download(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) TV prayer times");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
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
