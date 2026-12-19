package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** Handles market://launch?id=<package> (Android TV Remote "launch app" by package name), which the
 *  stock launcher normally serves: opens the app's TV launch intent, then the phone launch intent. */
public class AppLaunchActivity extends Activity {
    /** Who sent the link: the relay's alerts come from an adb shell ("am start"), apps and web pages don't. */
    private String getReferrerPackage() {
        android.net.Uri ref = getReferrer();
        return ref == null ? "" : String.valueOf(ref.getHost());
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Uri data = getIntent().getData();
            String pkg = data == null ? null : data.getQueryParameter("id");
            Config config = pkg == null ? null : Config.load(this);
            if (config != null && pkg.equals(getPackageName()) && "input_cycle".equals(data.getQueryParameter("action"))) {
                // Local: the Input button of a remote the TV never hears (the Chromecast's, via its Remote Relay).
                InputCycle.next(this, config.liveTvPackage);
            } else if (config != null && pkg.equals(getPackageName()) && "input".equals(data.getQueryParameter("action"))
                    && data.getQueryParameter("input") != null) {
                // Local: one HDMI input directly (the Chromecast's Home button, via its Remote Relay).
                InputCycle.show(this, config.liveTvPackage, data.getQueryParameter("input"));
            } else if (pkg != null && pkg.equals(getPackageName()) && "prayer".equals(data.getQueryParameter("action"))
                    && "com.android.shell".equals(getReferrerPackage())) {
                // Local: a prayer alert from the Chromecast's Remote Relay, over whatever is on (PrayerAlert).
                String kind = data.getQueryParameter("kind");
                if ("stop".equals(kind)) PrayerAlert.stop();
                else PrayerAlert.show(this, "now".equals(kind), nonNull(data.getQueryParameter("name")),
                        nonNull(data.getQueryParameter("time")));
            } else if (config != null && pkg.equals(config.liveTvPackage)) {
                // Local: the Live TV app opens like the TV button does (the tuner, volume from before HDMI 1).
                InputCycle.openLiveTv(this, config.liveTvPackage, config.launchActions.get(pkg));
            } else if (pkg != null) {
                Intent launch = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                if (launch == null) launch = getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        } catch (ActivityNotFoundException | SecurityException ignored) {
        } finally {
            finish();
        }
    }
}
