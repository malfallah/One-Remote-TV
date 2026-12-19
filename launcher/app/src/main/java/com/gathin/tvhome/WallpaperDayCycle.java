package com.gathin.tvhome;

import java.io.File;
import java.util.List;

/**
 * wallpaper_day_cycle: a collection of frames of one scene through a day, shown by the time instead of rotated.
 * The frames are drawn for a reference day with sunrise at 06:00 and sunset at 18:00, sorted by file name and
 * spread evenly over its 24 hours (48 frames: one every half hour). The real clock is stretched onto that day,
 * daylight onto daylight and night onto night, so the sun in the picture rises and sets with the real one
 * (config.xml's latitude and longitude, or {@link WallpaperMood}'s default times).
 */
final class WallpaperDayCycle {
    static final int REF_SUNRISE = 6 * 60, REF_SUNSET = 18 * 60;
    private static final int DAY = 24 * 60;

    private WallpaperDayCycle() {
    }

    /** The reference day's minute for this minute of the real day, given the real sunrise and sunset. */
    static double referenceMinute(int minute, int sunrise, int sunset) {
        if (sunset <= sunrise) return minute;   // no usable sun: the clock as it is
        minute = ((minute % DAY) + DAY) % DAY;
        if (minute >= sunrise && minute < sunset) {
            return REF_SUNRISE + (minute - sunrise) * (double) (REF_SUNSET - REF_SUNRISE) / (sunset - sunrise);
        }
        int night = DAY - (sunset - sunrise);
        int sinceSunset = ((minute - sunset) % DAY + DAY) % DAY;
        double ref = REF_SUNSET + sinceSunset * (double) (DAY - (REF_SUNSET - REF_SUNRISE)) / night;
        return ref % DAY;
    }

    /** Which of {@code count} frames covers this minute: the one whose slot of the reference day it falls in. */
    static int frame(int count, int minute, int sunrise, int sunset) {
        if (count <= 0) return -1;
        int index = (int) Math.floor(referenceMinute(minute, sunrise, sunset) * count / DAY);
        return Math.max(0, Math.min(count - 1, index));
    }

    static File pick(List<File> frames, int minute, int sunrise, int sunset) {
        int index = frame(frames.size(), minute, sunrise, sunset);
        return index < 0 ? null : frames.get(index);
    }
}
