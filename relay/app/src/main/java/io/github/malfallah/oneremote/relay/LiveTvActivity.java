package io.github.malfallah.oneremote.relay;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

/**
 * The "Live TV" tile on the Chromecast: switches the TV to its Live TV (antenna tuner), as the Netflix button does,
 * through the relay's connection. Shows nothing of its own; the Chromecast remote then drives Live TV.
 */
public class LiveTvActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        RelayService relay = RelayService.running;
        if (relay == null || !relay.openLiveTv()) {
            Toast.makeText(this, R.string.live_tv_unreachable, Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
