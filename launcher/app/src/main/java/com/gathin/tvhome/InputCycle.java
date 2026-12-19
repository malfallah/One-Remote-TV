package com.gathin.tvhome;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Local option input_key_cycle (config.xml): the remote's Input button switches straight to the next HDMI port with
 * a device connected, in port order, then this launcher's Home, and round again, instead of opening an input menu. Android has no public "current input", so
 * the last input switched to by the launcher (this cycle, home_input) is remembered and the next press goes on from it.
 */
final class InputCycle {

    private static final String PREFS = "input_cycle";
    private static final String KEY_CURRENT = "current";
    /** Stands for this launcher's Home in the cycle. */
    static final String HOME = "home";
    /** max_volume_input: the volume from before that input took it to the maximum; absent while not raised. */
    private static final String KEY_VOLUME_BEFORE = "volume_before";

    private InputCycle() {
    }

    /** Notes the input the launcher just switched to (or HOME), so the next Input press continues from it. Also
     *  max_volume_input (config.xml): switching to that input raises the TV volume to the maximum, and switching
     *  anywhere else puts back the volume from before. */
    static void remember(Context context, String inputId) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor edit = prefs.edit().putString(KEY_CURRENT, inputId);
        String maxInput = context.getString(R.string.max_volume_input).trim();
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (!maxInput.isEmpty() && audio != null) {
            try {
                if (maxInput.equals(inputId)) {
                    if (!prefs.contains(KEY_VOLUME_BEFORE)) {
                        edit.putInt(KEY_VOLUME_BEFORE, audio.getStreamVolume(AudioManager.STREAM_MUSIC));
                    }
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                            audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0);
                } else if (prefs.contains(KEY_VOLUME_BEFORE)) {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, prefs.getInt(KEY_VOLUME_BEFORE, 0), 0);
                    edit.remove(KEY_VOLUME_BEFORE);
                }
            } catch (SecurityException ignored) {
                // Do Not Disturb can refuse volume changes; the switch itself goes on.
            }
        }
        edit.apply();
    }

    /** The Live TV app on its launch_actions entry (the tuner on this TV), else its normal start screen. Leaves
     *  max_volume_input's input, so its volume from before comes back. Used by the TV button (InputKeyService) and
     *  market://launch?id=<live tv package> (AppLaunchActivity, which the Chromecast's Remote Relay sends). */
    static void openLiveTv(Context context, String liveTvPackage, String launchAction) {
        if (liveTvPackage.isEmpty()) return;
        Intent i = launchAction != null && LaunchActions.inputId(launchAction) == null
                ? LaunchActions.intent(liveTvPackage, launchAction)
                : context.getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPackage);
        if (i == null) return;
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            remember(context, liveTvPackage);
        } catch (ActivityNotFoundException | SecurityException ignored) {
        }
    }

    /** Switches to the connected HDMI port after the remembered one. Returns false when none is connected. */
    static boolean next(Context context, String liveTvPackage) {
        TvInputManager tim = (TvInputManager) context.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return false;
        List<String> connected = new ArrayList<>();
        for (TvInputInfo info : tim.getTvInputList()) {
            // Ports only: a CEC device is a child input of its port, and AV jacks cannot tell whether anything is plugged in.
            if (!info.isPassthroughInput() || info.isHidden(context) || info.getParentId() != null
                    || info.getType() != TvInputInfo.TYPE_HDMI) continue;
            if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) connected.add(info.getId());
        }
        if (connected.isEmpty()) return false;
        Collections.sort(connected);
        connected.add(HOME);
        String current = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CURRENT, "");
        String target = connected.get((connected.indexOf(current) + 1) % connected.size());
        if (HOME.equals(target)) {
            try {
                context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .setPackage(context.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException e) {
                return false;
            }
            remember(context, HOME);
            return true;
        }
        return show(context, liveTvPackage, target);
    }

    /** Switches straight to one HDMI input, e.g. market://launch?id=<this>&action=input&input=<id>, which the
     *  Chromecast's Remote Relay sends for its Home button. */
    static boolean show(Context context, String liveTvPackage, String inputId) {
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(TvContract.buildChannelUriForPassthroughInput(inputId), "vnd.android.cursor.item/channel")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(liveTvPackage.isEmpty() ? view : new Intent(view).setPackage(liveTvPackage));
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
        remember(context, inputId);
        return true;
    }
}
