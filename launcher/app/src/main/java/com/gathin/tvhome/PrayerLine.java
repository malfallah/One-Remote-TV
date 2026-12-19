package com.gathin.tvhome;

import android.app.Activity;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Local option prayer_authority (config.xml): the Hijri date under the date, and the next prayer under the clock,
 * from the Weather app's PrayerProvider (Al Manar's times for Beirut; the launcher itself stays offline). Fifteen
 * minutes before a prayer the line turns amber and counts down; for fifteen minutes after, it says the time has come.
 */
final class PrayerLine {

    /** Shown in turn through the day: the prayers and sunrise (no imsak or midnight). */
    private static final String[] SHOWN = {"fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"};
    private static final String[] PRAYERS = {"fajr", "dhuhr", "asr", "maghrib", "isha"};
    private static final int SOON_MIN = 15;
    private static final int NOW_MIN = 15;

    private final Activity activity;
    private final Handler handler;
    private final Uri uri;
    private final TextView line;
    private final TextView hijri;
    /** {key, Arabic name, minutes of the day}, in the day's order. */
    private volatile List<Object[]> times = new ArrayList<>();
    private volatile String hijriText = "";
    private String readFor = "";
    private long readAt;

    /** {@code line} and {@code hijri} are the layout's views for them (big_welcome has its own pair). */
    PrayerLine(Activity activity, Handler handler, String authority, TextView line, TextView hijri) {
        this.activity = activity;
        this.handler = handler;
        uri = Uri.parse("content://" + authority + "/today");
        this.line = line;
        this.hijri = hijri;
    }

    /** True when the layout has the views (not every layout does). */
    boolean usable() {
        return line != null && hijri != null;
    }

    /** Once a minute and on every return to Home; rereads the times after midnight and every half hour. */
    void update() {
        String today = LocalDate.now().toString();
        if (!today.equals(readFor) || SystemClock.elapsedRealtime() - readAt > 30 * 60 * 1000L) {
            readFor = today;
            readAt = SystemClock.elapsedRealtime();
            new Thread(this::read, "prayer-times").start();
        }
        show();
    }

    private void read() {
        List<Object[]> fresh = new ArrayList<>();
        String h = "";
        try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                String[] hm = c.getString(c.getColumnIndexOrThrow("time")).split(":");
                fresh.add(new Object[] {c.getString(c.getColumnIndexOrThrow("key")), c.getString(c.getColumnIndexOrThrow("name")),
                        Integer.parseInt(hm[0]) * 60 + Integer.parseInt(hm[1])});
                // Yesterday's date right after midnight would be wrong by a day; times move a minute at most.
                int staleColumn = c.getColumnIndex("stale");
                h = staleColumn >= 0 && c.getInt(staleColumn) != 0 ? "" : c.getString(c.getColumnIndexOrThrow("hijri"));
            }
        } catch (RuntimeException ignored) {
            // The Weather app missing or offline with nothing saved yet: no prayer line.
        }
        String hijriNow = h;
        handler.post(() -> {
            times = fresh;
            hijriText = hijriNow;
            show();
        });
    }

    private void show() {
        if (!usable()) return;
        hijri.setText(hijriText);
        hijri.setVisibility(hijriText.isEmpty() ? View.GONE : View.VISIBLE);
        List<Object[]> day = times;
        if (day.isEmpty()) {
            line.setVisibility(View.GONE);
            return;
        }
        int now = LocalTime.now().getHour() * 60 + LocalTime.now().getMinute();
        // A prayer whose time came in the last NOW_MIN minutes.
        for (Object[] t : day) {
            int at = (Integer) t[2];
            if (isPrayer((String) t[0]) && now >= at && now < at + NOW_MIN) {
                style(2);
                line.setText("حان الآن موعد صلاة " + t[1] + "  ·  " + clock(at));
                line.setVisibility(View.VISIBLE);
                return;
            }
        }
        Object[] next = null;
        Object[] after = null;
        for (Object[] t : day) {
            String key = (String) t[0];
            if (!wanted(key) || (Integer) t[2] <= now) continue;
            if (next == null) next = t;
            else if (after == null) after = t;
        }
        if (next == null) {
            // After Isha: tomorrow's Fajr, close to today's (it moves about a minute a day).
            for (Object[] t : day) if ("fajr".equals(t[0])) next = t;
            if (next == null) {
                line.setVisibility(View.GONE);
                return;
            }
        }
        int at = (Integer) next[2];
        int left = at - now;
        if (isPrayer((String) next[0]) && left > 0 && left <= SOON_MIN) {
            style(1);
            line.setText("صلاة " + next[1] + " بعد " + left + " دقيقة  ·  " + clock(at));
        } else {
            style(0);
            String text = next[1] + "  " + clock(at);
            if (after != null) text += "     ·     " + after[1] + "  " + clock((Integer) after[2]);
            line.setText(text);
        }
        line.setVisibility(View.VISIBLE);
    }

    private static boolean wanted(String key) {
        for (String k : SHOWN) if (k.equals(key)) return true;
        return false;
    }

    private static boolean isPrayer(String key) {
        for (String k : PRAYERS) if (k.equals(key)) return true;
        return false;
    }

    private String clock(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (!DateFormat.is24HourFormat(activity)) h = h % 12 == 0 ? 12 : h % 12;
        return h + ":" + (m < 10 ? "0" : "") + m;
    }

    /** 0 calm, 1 soon (amber outline), 2 now (amber fill). */
    private void style(int level) {
        float dp = activity.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(20 * dp);
        if (level == 2) {
            bg.setColor(0xFFFAC775);
            line.setTextColor(0xFF412402);
        } else if (level == 1) {
            bg.setColor(0x33EF9F27);
            bg.setStroke((int) (1.5f * dp), 0xFFEF9F27);
            line.setTextColor(0xFFFAC775);
        } else {
            bg.setColor(0x26FFFFFF);
            bg.setStroke((int) dp, 0x40FFFFFF);
            line.setTextColor(0xE6FFFFFF);
        }
        line.setBackground(bg);
    }
}
