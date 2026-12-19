package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The prayer alert's card, in the Home screens' style: dark glass, a thin light edge, the prayer's name large in
 * Arabic, its time set like the clock, and a line that runs down while the card shows. Amber edge and badge at the
 * time itself, calm white ten minutes before. The same file lives in Remote Relay (io.github.malfallah.oneremote.relay).
 */
final class PrayerCard {

    private PrayerCard() {
    }

    /** {@code time} is "HH:mm"; shown in the device's 12- or 24-hour style. */
    static View build(Context context, boolean now, String name, String time, long showMs) {
        float dp = context.getResources().getDisplayMetrics().density;
        int accent = now ? 0xFFF5C26B : 0xFFE8E4F4;

        FrameLayout card = new FrameLayout(context);
        GradientDrawable glass = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                now ? new int[] {0xFC2A1D10, 0xFC161020} : new int[] {0xFC1C1830, 0xFC0E0C18});
        glass.setCornerRadius(26 * dp);
        glass.setStroke((int) Math.max(1, dp), now ? 0x99F5C26B : 0x33FFFFFF);
        card.setBackground(glass);
        card.setElevation(18 * dp);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (30 * dp), (int) (22 * dp), (int) (30 * dp), (int) (24 * dp));

        // The time, light and large like the Home clock, behind a hairline.
        View rule = new View(context);
        rule.setBackgroundColor(0x26FFFFFF);
        TextView clock = text(context, clock(context, time), 46, accent, true);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams clockLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clockLp.setMarginEnd((int) (26 * dp));
        row.addView(clock, clockLp);
        row.addView(rule, new LinearLayout.LayoutParams((int) Math.max(1, dp), (int) (58 * dp)));

        // A round badge with the mosque, tinted like the card's edge.
        TextView badge = new TextView(context);
        badge.setText("🕌");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(now ? 0x33F5C26B : 0x1AFFFFFF);
        circle.setStroke((int) Math.max(1, dp), now ? 0x80F5C26B : 0x26FFFFFF);
        badge.setBackground(circle);

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        wordsLp.setMarginStart((int) (28 * dp));
        wordsLp.setMarginEnd((int) (22 * dp));
        row.addView(words, wordsLp);
        row.addView(badge, new LinearLayout.LayoutParams((int) (64 * dp), (int) (64 * dp)));

        TextView kicker = text(context, now ? "حان الآن موعد الصلاة" : "بعد عشر دقائق", 15, accent, false);
        kicker.setAlpha(0.85f);
        kicker.setLetterSpacing(0.04f);
        words.addView(kicker);
        TextView title = text(context, "صلاة " + name, 34, 0xFFFFFFFF, false);
        title.setPadding(0, (int) (2 * dp), 0, (int) (2 * dp));
        words.addView(title);
        TextView line = text(context, (now ? "قوموا إلى الصلاة" : "استعدّوا للوضوء") + "   ·   رجوع للإغلاق", 15, 0x99FFFFFF, false);
        words.addView(line);

        card.addView(row, new FrameLayout.LayoutParams((int) (720 * dp), FrameLayout.LayoutParams.WRAP_CONTENT));

        // A thin line along the bottom that runs down while the card shows.
        View progress = new View(context);
        GradientDrawable bar = new GradientDrawable();
        bar.setCornerRadius(2 * dp);
        bar.setColor(accent);
        progress.setBackground(bar);
        progress.setAlpha(now ? 0.9f : 0.5f);
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams((int) (720 * dp - 60 * dp), (int) (3 * dp),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.bottomMargin = (int) (10 * dp);
        card.addView(progress, barLp);
        progress.post(() -> {
            progress.setPivotX(progress.getWidth());
            ValueAnimator run = ValueAnimator.ofFloat(1f, 0f);
            run.setDuration(showMs);
            run.setInterpolator(new LinearInterpolator());
            run.addUpdateListener(a -> progress.setScaleX((Float) a.getAnimatedValue()));
            run.start();
        });

        // In from just above, settling softly.
        card.setAlpha(0f);
        card.setTranslationY(-24 * dp);
        card.animate().alpha(1f).translationY(0f).setDuration(420).setInterpolator(new DecelerateInterpolator(2f)).start();
        return card;
    }

    /**
     * The adhan to play at the time: res/raw/athan_full (.mp3 or .ogg), which setup.sh adds from ADHAN_FILE. None is
     * included in this project; without one the chime plays.
     */
    static int adhan(Context context) {
        int id = context.getResources().getIdentifier("athan_full", "raw", context.getPackageName());
        return id != 0 ? id : context.getResources().getIdentifier("prepare_chime", "raw", context.getPackageName());
    }

    /** How long a sound in res/raw plays, so the card stays exactly as long as the athan (any athan file). */
    static long soundMs(Context context, int res) {
        try {
            android.media.MediaPlayer p = android.media.MediaPlayer.create(context, res);
            if (p == null) return 0;
            long ms = p.getDuration();
            p.release();
            return Math.max(0, ms);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Fades the card out, then runs {@code done} (which removes it). */
    static void dismiss(View card, Runnable done) {
        float dp = card.getResources().getDisplayMetrics().density;
        card.animate().cancel();
        card.animate().alpha(0f).translationY(-16 * dp).setDuration(260).withEndAction(done).start();
    }

    private static TextView text(Context context, String s, int sp, int color, boolean latin) {
        TextView v = new TextView(context);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setIncludeFontPadding(false);
        v.setSingleLine(true);
        if (!latin) v.setTextDirection(View.TEXT_DIRECTION_RTL);
        return v;
    }

    private static String clock(Context context, String time) {
        String[] hm = time.split(":");
        if (hm.length != 2) return time;
        int h = Integer.parseInt(hm[0].trim());
        if (!DateFormat.is24HourFormat(context)) h = h % 12 == 0 ? 12 : h % 12;
        return h + ":" + hm[1].trim();
    }
}
