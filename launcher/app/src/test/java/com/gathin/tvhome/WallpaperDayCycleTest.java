package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Plain JVM tests for wallpaper_day_cycle: the real clock stretched onto the frames' reference day. */
public class WallpaperDayCycleTest {
    private static final int RISE = 6 * 60 + 30, SET = 17 * 60;   // a winter day

    @Test
    public void sunriseAndSunsetLandOnTheReferenceOnes() {
        assertEquals(WallpaperDayCycle.REF_SUNRISE, WallpaperDayCycle.referenceMinute(RISE, RISE, SET), 1e-9);
        assertEquals(WallpaperDayCycle.REF_SUNSET, WallpaperDayCycle.referenceMinute(SET, RISE, SET), 1e-9);
    }

    @Test
    public void middayIsTheReferenceNoonAndTheMiddleOfTheNightIsMidnight() {
        assertEquals(12 * 60, WallpaperDayCycle.referenceMinute((RISE + SET) / 2, RISE, SET), 0.6);
        int midnight = (SET + (24 * 60 - SET + RISE) / 2) % (24 * 60);
        assertEquals(0, WallpaperDayCycle.referenceMinute(midnight, RISE, SET) % (24 * 60), 0.6);
    }

    @Test
    public void framesFollowTheSlots() {
        assertEquals(12, WallpaperDayCycle.frame(48, RISE, RISE, SET));       // 06:00 of 48 half-hour slots
        assertEquals(36, WallpaperDayCycle.frame(48, SET, RISE, SET));        // 18:00
        assertEquals(11, WallpaperDayCycle.frame(48, RISE - 1, RISE, SET));   // 05:30-06:00, just before sunrise
        assertEquals(0, WallpaperDayCycle.frame(48, 23 * 60 + 46, RISE, SET)); // past the night's midpoint
        assertEquals(0, WallpaperDayCycle.frame(1, 13 * 60, RISE, SET));
        assertEquals(-1, WallpaperDayCycle.frame(0, 13 * 60, RISE, SET));
    }

    @Test
    public void noUsableSunKeepsTheClock() {
        assertEquals(3, WallpaperDayCycle.frame(24, 3 * 60 + 10, 0, 0));
    }
}
