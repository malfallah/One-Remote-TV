package com.gathin.tvhome;

import android.app.Activity;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Local option relay_status_authority (config.xml): a small "TV" pill before the top buttons, with a green dot while
 * the Chromecast remote's link to the TV (Remote Relay) is healthy and a red one, plus a short reason, when it needs
 * someone. The relay checks itself all the time (TV link, volume reader, approvals, helpers, storage); a card with
 * what to do takes the weather's place only while something is wrong.
 */
final class HomeStatus {

    private final Activity activity;
    private final Handler handler;
    private final Uri uri;
    private final TextView pill;
    private final View card;
    private final TextView cardText;
    private final HomeWeather weather;
    /** Right after power-on the relay is still connecting: a problem counts only once it has lasted this long. */
    private static final long GRACE_MS = 60000;
    /** Since when the current problem has been reported (elapsedRealtime); 0 while all is well. */
    private long problemSince;
    private final Runnable recheck = this::update;

    HomeStatus(Activity activity, Handler handler, String authority, HomeWeather weather) {
        this.activity = activity;
        this.handler = handler;
        this.weather = weather;
        uri = Uri.parse("content://" + authority + "/status");
        card = activity.findViewById(R.id.homeProblem);
        cardText = activity.findViewById(R.id.homeProblemText);
        LinearLayout bar = activity.findViewById(R.id.topButtons);
        float dp = activity.getResources().getDisplayMetrics().density;
        pill = new TextView(activity);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        pill.setTextColor(0xFFFFFFFF);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding((int) (16 * dp), (int) (8 * dp), (int) (18 * dp), (int) (8 * dp));
        pill.setFocusable(false);
        pill.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMarginEnd((int) (12 * dp));
        if (bar != null) bar.addView(pill, 0, lp);
    }

    /** True when the layout has the card (not every layout does). */
    boolean usable() {
        return card != null && cardText != null;
    }

    /** On every return to Home and once a minute; reads off the UI thread. */
    void update() {
        new Thread(() -> {
            boolean known = false;
            boolean tv = false;
            String problem = "";
            try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    known = true;
                    tv = c.getInt(c.getColumnIndexOrThrow("tv")) == 1;
                    problem = c.getString(c.getColumnIndexOrThrow("problem"));
                    if (c.getInt(c.getColumnIndexOrThrow("running")) == 0) problem = "Remote Relay is off (Settings > Accessibility)";
                }
            } catch (RuntimeException e) {
                known = true;
                problem = "Remote Relay is not installed";
            }
            boolean shown = known;
            boolean linked = tv;
            String why = problem == null ? "" : problem;
            handler.post(() -> show(shown, linked, why));
        }, "home-status").start();
    }

    private void show(boolean known, boolean tv, String problem) {
        if (!known) {
            pill.setVisibility(View.GONE);
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (problem.isEmpty()) problemSince = 0;
        else if (problemSince == 0) problemSince = now;
        // Shown only once it has lasted a minute (and never in the Chromecast's first minute after boot), so a
        // relay that is still starting or connecting doesn't flash red; checked again when the minute is up.
        boolean waiting = !problem.isEmpty() && (now - problemSince < GRACE_MS || now < GRACE_MS * 2);
        handler.removeCallbacks(recheck);
        if (waiting) handler.postDelayed(recheck, GRACE_MS + 2000);
        boolean bad = !problem.isEmpty() && !waiting;
        int dot = bad ? 0xFFE24B4A : tv ? 0xFF5DCAA5 : 0xFF888780;
        String label = bad ? "TV link needs you" : "TV";
        SpannableString text = new SpannableString("●  " + label);
        text.setSpan(new ForegroundColorSpan(dot), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        pill.setText(text);
        float dp = activity.getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(40 * dp);
        bg.setColor(bad ? 0x33E24B4A : 0x1AFFFFFF);
        bg.setStroke((int) (1.5f * dp), bad ? 0xFFF09595 : 0x40FFFFFF);
        pill.setBackground(bg);
        pill.setVisibility(View.VISIBLE);
        if (usable()) {
            card.setVisibility(bad ? View.VISIBLE : View.GONE);
            cardText.setText(problem);
        }
        if (weather != null) weather.setSuppressed(bad);
    }
}
