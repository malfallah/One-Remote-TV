package io.github.malfallah.oneremote.channels;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * The Channels folder: the TV's favourite channels (marked in TCL's Live TV) as tiles over Home, like a folder on a
 * phone. OK switches the TV to that channel through Remote Relay; holding OK renames a tile (kept here, on the
 * Chromecast); Back closes it.
 */
public class ChannelsActivity extends Activity {

    private static final Uri RELAY = Uri.parse("content://io.github.malfallah.oneremote.relay.status");
    private static final int PER_ROW = 5;
    /** Tile colours, picked by channel number so a channel keeps its colour. */
    private static final int[] COLOURS = {0xFF7A1F1F, 0xFF1B2F55, 0xFF14532D, 0xFF4A1F5C, 0xFF7C2D12, 0xFF134E4A,
            0xFF3730A3, 0xFF831843, 0xFF365314, 0xFF1E3A8A};

    private SharedPreferences names;
    private float dp;
    private LinearLayout panel;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        names = getSharedPreferences("names", MODE_PRIVATE);
        dp = getResources().getDisplayMetrics().density;
        try {
            getContentResolver().call(RELAY, "refresh", null, null);
        } catch (RuntimeException ignored) {
        }
        build();
        // The relay rereads the TV's favourites now; show them when they differ from what was shown.
        String before = signature(read());
        panel.postDelayed(() -> {
            if (!isFinishing() && !signature(read()).equals(before)) build();
        }, 4000);
    }

    private static String signature(List<String[]> channels) {
        StringBuilder s = new StringBuilder();
        for (String[] c : channels) s.append(c[0]).append('=').append(c[1]).append(';');
        return s.toString();
    }

    private void build() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(36), px(28), px(36), px(26));
        GradientDrawable glass = new GradientDrawable();
        glass.setCornerRadius(px(28));
        glass.setColor(0xE6141020);
        glass.setStroke(px(1), 0x40FFFFFF);
        panel.setBackground(glass);

        panel.addView(text(getString(R.string.title), 26, Color.WHITE));
        TextView hint = text(getString(R.string.hint), 14, 0x99FFFFFF);
        hint.setPadding(0, px(4), 0, px(18));
        panel.addView(hint);

        List<String[]> channels = read();
        if (channels.isEmpty()) {
            TextView empty = text(getString(R.string.empty), 18, 0xCCFFFFFF);
            empty.setMaxWidth(px(620));
            panel.addView(empty);
        }
        LinearLayout row = null;
        View first = null;
        for (int i = 0; i < channels.size(); i++) {
            if (i % PER_ROW == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                panel.addView(row);
            }
            View tile = tile(channels.get(i)[0], channels.get(i)[1]);
            row.addView(tile);
            if (first == null) first = tile;
        }

        LinearLayout root = new LinearLayout(this);
        root.setGravity(Gravity.CENTER);
        root.addView(panel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        if (first != null) first.requestFocus();
    }

    /** {number, name as the TV has it} per favourite, from Remote Relay. */
    private List<String[]> read() {
        List<String[]> out = new ArrayList<>();
        try (Cursor c = getContentResolver().query(Uri.withAppendedPath(RELAY, "channels"), null, null, null, null)) {
            while (c != null && c.moveToNext()) out.add(new String[] {c.getString(0), c.getString(1)});
        } catch (RuntimeException ignored) {
            // Remote Relay not installed or not running: an empty folder that says what to do.
        }
        return out;
    }

    private String label(String number, String tvName) {
        String own = names.getString(number, "");
        if (!own.isEmpty()) return own;
        if (tvName != null && !tvName.trim().isEmpty()) return tvName.trim();
        return getString(R.string.channel, number);
    }

    private View tile(String number, String tvName) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setFocusable(true);
        tile.setPadding(px(10), px(10), px(10), px(10));
        int colour = COLOURS[Math.abs(number.hashCode()) % COLOURS.length];
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] {android.R.attr.state_focused}, rounded(colour, Color.WHITE));
        bg.addState(new int[] {}, rounded(colour, 0x00000000));
        tile.setBackground(bg);
        TextView name = text(label(number, tvName), 20, Color.WHITE);
        name.setMaxLines(2);
        tile.addView(name);
        tile.addView(text(number, 14, 0xB3FFFFFF));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(168), px(104));
        lp.setMargins(px(8), px(8), px(8), px(8));
        tile.setLayoutParams(lp);
        tile.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.08f : 1f).scaleY(focused ? 1.08f : 1f)
                .setDuration(120).start());
        tile.setOnClickListener(v -> watch(number));
        tile.setOnLongClickListener(v -> {
            rename(number, tvName);
            return true;
        });
        return tile;
    }

    private void watch(String number) {
        boolean ok = false;
        try {
            Bundle r = getContentResolver().call(RELAY, "tune", number, null);
            ok = r != null && r.getBoolean("ok");
        } catch (RuntimeException ignored) {
        }
        if (!ok) Toast.makeText(this, R.string.unreachable, Toast.LENGTH_LONG).show();
        finish();
    }

    private void rename(String number, String tvName) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setText(names.getString(number, ""));
        field.setHint(R.string.rename_hint);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.rename, number))
                .setView(field)
                .setPositiveButton(R.string.save, (d, w) -> {
                    names.edit().putString(number, field.getText().toString().trim()).apply();
                    build();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // Menu renames too, for remotes whose long press does nothing.
        if (keyCode == KeyEvent.KEYCODE_MENU && getCurrentFocus() != null && getCurrentFocus().isLongClickable()) {
            return getCurrentFocus().performLongClick();
        }
        return super.onKeyDown(keyCode, event);
    }

    private GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(px(16));
        d.setColor(fill);
        d.setStroke(px(3), stroke);
        return d;
    }

    private TextView text(String s, int sp, int colour) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextColor(colour);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private int px(int dps) {
        return Math.round(dps * dp);
    }
}
