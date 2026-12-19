package io.github.sumyabazar1.weather;

import android.icu.util.IslamicCalendar;
import android.icu.util.ULocale;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Prayer times calculated on the device, for any place, with the common methods (the PrayTimes.org formulas: the
 * sun's position for the day, then the times the sun reaches each method's angles). The alternative to reading them
 * from Al Manar (PrayerProvider); chosen with prayer_source "calculated". Also a Hijri date from the Umm al-Qura
 * calendar, moved by hijri_offset days for a local moon sighting.
 */
final class PrayerCalc {

    /** {fajr angle, isha angle or minutes after maghrib (negative), maghrib angle (0 = sunset), Jafari midnight 1/0}. */
    private static final Map<String, double[]> METHODS = new LinkedHashMap<>();

    static {
        METHODS.put("jafari", new double[] {16, 14, 4, 1});     // Shia Ithna-Ashari, Leva Institute, Qum
        METHODS.put("tehran", new double[] {17.7, 14, 4.5, 1}); // Institute of Geophysics, University of Tehran
        METHODS.put("mwl", new double[] {18, 17, 0, 0});        // Muslim World League
        METHODS.put("isna", new double[] {15, 15, 0, 0});       // Islamic Society of North America
        METHODS.put("egypt", new double[] {19.5, 17.5, 0, 0});  // Egyptian General Authority of Survey
        METHODS.put("makkah", new double[] {18.5, -90, 0, 0});  // Umm al-Qura, Makkah: Isha 90 minutes after Maghrib
        METHODS.put("karachi", new double[] {18, 18, 0, 0});    // University of Islamic Sciences, Karachi
    }

    private static final String[] HIJRI_MONTHS = {"محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى",
            "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة"};

    private PrayerCalc() {
    }

    static boolean knows(String method) {
        return METHODS.containsKey(method);
    }

    /** The day's times as "HH:mm", keyed like PrayerProvider.TIMES (imsak, fajr, sunrise, ..., midnight). */
    static Map<String, String> times(LocalDate date, double lat, double lng, String method) {
        double[] m = METHODS.containsKey(method) ? METHODS.get(method) : METHODS.get("jafari");
        double zone = ZoneId.systemDefault().getRules().getOffset(date.atStartOfDay(ZoneId.systemDefault()).toInstant())
                .getTotalSeconds() / 3600.0;
        double jd = julian(date.getYear(), date.getMonthValue(), date.getDayOfMonth()) - lng / (15 * 24.0);

        // First guesses as fractions of the day, then the times themselves.
        double fajr = sunAngleTime(jd, 5 / 24.0, m[0], lat, true);
        double sunrise = sunAngleTime(jd, 6 / 24.0, 0.833, lat, true);
        double dhuhr = midDay(jd, 12 / 24.0);
        double asr = asrTime(jd, 13 / 24.0, 1, lat);
        double sunset = sunAngleTime(jd, 18 / 24.0, 0.833, lat, false);
        double maghrib = m[2] > 0 ? sunAngleTime(jd, 18 / 24.0, m[2], lat, false) : sunset;
        double isha = m[1] < 0 ? maghrib - m[1] / 60.0 : sunAngleTime(jd, 18 / 24.0, m[1], lat, false);
        double nextFajr = fajr + 24;
        double midnight = m[3] == 1 ? sunset + (nextFajr - sunset) / 2 : sunset + (sunrise + 24 - sunset) / 2;
        double imsak = fajr - 10 / 60.0;

        double shift = zone - lng / 15.0;
        Map<String, String> out = new LinkedHashMap<>();
        out.put("imsak", hm(imsak + shift));
        out.put("fajr", hm(fajr + shift));
        out.put("sunrise", hm(sunrise + shift));
        out.put("dhuhr", hm(dhuhr + shift));
        out.put("asr", hm(asr + shift));
        out.put("maghrib", hm(maghrib + shift));
        out.put("isha", hm(isha + shift));
        out.put("midnight", hm(midnight + shift));
        return out;
    }

    /** "19 جمادى الآخرة 1448", Umm al-Qura, moved by {@code offset} days. */
    static String hijri(LocalDate date, int offset) {
        LocalDate d = date.plusDays(offset);
        IslamicCalendar cal = new IslamicCalendar(ULocale.forLanguageTag("ar"));
        cal.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
        java.util.Calendar g = java.util.Calendar.getInstance();
        g.clear();
        g.set(d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth(), 12, 0);
        cal.setTimeInMillis(g.getTimeInMillis());
        return cal.get(IslamicCalendar.DAY_OF_MONTH) + " " + HIJRI_MONTHS[cal.get(IslamicCalendar.MONTH)] + " "
                + cal.get(IslamicCalendar.YEAR);
    }

    // ---- the sun -----------------------------------------------------------------------------------------------

    private static double julian(int year, int month, int day) {
        if (month <= 2) {
            year -= 1;
            month += 12;
        }
        double a = Math.floor(year / 100.0);
        double b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (year + 4716)) + Math.floor(30.6001 * (month + 1)) + day + b - 1524.5;
    }

    /** {declination, equation of time} for a Julian date. */
    private static double[] sunPosition(double jd) {
        double d = jd - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * d);
        double q = fixAngle(280.459 + 0.98564736 * d);
        double l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g));
        double e = 23.439 - 0.00000036 * d;
        double ra = darctan2(dcos(e) * dsin(l), dcos(l)) / 15;
        double eqt = q / 15 - fixHour(ra);
        double decl = darcsin(dsin(e) * dsin(l));
        return new double[] {decl, eqt};
    }

    private static double midDay(double jd, double portion) {
        double eqt = sunPosition(jd + portion)[1];
        return fixHour(12 - eqt);
    }

    private static double sunAngleTime(double jd, double portion, double angle, double lat, boolean beforeNoon) {
        double decl = sunPosition(jd + portion)[0];
        double noon = midDay(jd, portion);
        double cos = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat));
        double t = darccos(Math.max(-1, Math.min(1, cos))) / 15.0;
        return noon + (beforeNoon ? -t : t);
    }

    private static double asrTime(double jd, double portion, double factor, double lat) {
        double decl = sunPosition(jd + portion)[0];
        double angle = -darccot(factor + dtan(Math.abs(lat - decl)));
        return sunAngleTime(jd, portion, angle, lat, false);
    }

    private static String hm(double hours) {
        double h = fixHour(hours + 0.5 / 60);   // to the nearest minute
        int hh = (int) Math.floor(h);
        int mm = (int) Math.floor((h - hh) * 60);
        return String.format(Locale.ROOT, "%02d:%02d", hh, mm);
    }

    private static double dsin(double d) {
        return Math.sin(Math.toRadians(d));
    }

    private static double dcos(double d) {
        return Math.cos(Math.toRadians(d));
    }

    private static double dtan(double d) {
        return Math.tan(Math.toRadians(d));
    }

    private static double darcsin(double x) {
        return Math.toDegrees(Math.asin(x));
    }

    private static double darccos(double x) {
        return Math.toDegrees(Math.acos(x));
    }

    private static double darctan2(double y, double x) {
        return Math.toDegrees(Math.atan2(y, x));
    }

    private static double darccot(double x) {
        return Math.toDegrees(Math.atan(1 / x));
    }

    private static double fixAngle(double a) {
        a = a - 360 * Math.floor(a / 360);
        return a < 0 ? a + 360 : a;
    }

    private static double fixHour(double a) {
        a = a - 24 * Math.floor(a / 24);
        return a < 0 ? a + 24 : a;
    }
}
