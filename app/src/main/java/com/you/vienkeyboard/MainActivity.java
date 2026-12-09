package com.you.vienkeyboard;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("vien_prefs", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(24), pad, dp(24));

        TextView title = new TextView(this);
        title.setText("ViEn Keyboard");
        title.setTextSize(24);
        title.setPadding(0, 0, 0, dp(8));
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("A lightweight Vietnamese (Telex) + English keyboard.\n\nSetup:\n1. Enable the keyboard in system settings.\n2. Switch to ViEn Keyboard when typing.");
        desc.setTextSize(15);
        desc.setPadding(0, 0, 0, dp(16));
        root.addView(desc);

        Button enable = new Button(this);
        enable.setText("1. Enable keyboard");
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        root.addView(enable);

        Button pick = new Button(this);
        pick.setText("2. Switch to ViEn Keyboard");
        pick.setOnClickListener(v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        root.addView(pick);

        root.addView(section("Typing"));
        root.addView(toggle("Auto-capitalize sentences", "auto_cap", true, prefs));
        root.addView(toggle("Autocorrect (EN/VI)", "autocorrect", true, prefs));
        root.addView(toggle("Start in Vietnamese mode", "vi_mode", true, prefs));
        root.addView(toggle("Underline-less composing (no underline while typing, fcitx-lotus style)", "underline_compose", false, prefs));
        root.addView(toggle("Key press popup bubble (can feel sluggish on some devices)", "key_popup", false, prefs));
        root.addView(toggle("Haptic feedback on key press", "haptics", true, prefs));
        root.addView(toggle("Fast performance profile (80ms anim, 0.96 press scale, 300ms long-press, tighter spacing, light haptic, immediate input)", "perf_fast", true, prefs));

        root.addView(section("Layout"));
        root.addView(layoutStyleControl(prefs));
        root.addView(chinControl(prefs));
        root.addView(toggle("Add system nav-bar inset to chin (only if keys go under nav bar)", "chin_add_nav_inset", false, prefs));
        root.addView(rowHeightControl(prefs));

        TextView tips = new TextView(this);
        tips.setText("\nTips:\n• Double-space inserts a period.\n• Swipe left on backspace to delete a word.\n• Swipe on the spacebar to move the cursor.\n• Long-press a letter for accents.\n• Long-press Shift to lock caps.\n• Tap VI/EN on the bar to switch language.");
        tips.setTextSize(14);
        tips.setPadding(0, dp(16), 0, 0);
        root.addView(tips);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);
    }

    private TextView section(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(13);
        tv.setAllCaps(true);
        tv.setPadding(0, dp(20), 0, dp(6));
        return tv;
    }

    private LinearLayout toggle(String label, String key, boolean def, SharedPreferences prefs) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(16);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(prefs.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, v) -> prefs.edit().putBoolean(key, v).apply());
        row.addView(tv);
        row.addView(sw);
        return row;
    }

    private LinearLayout chinControl(SharedPreferences prefs) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(6));

        final TextView label = new TextView(this);
        final int[] value = {prefs.getInt("chin_dp", 12)};
        label.setText("Bottom chin height: " + value[0] + " dp");
        label.setTextSize(15);
        wrap.addView(label);

        android.widget.SeekBar seek = new android.widget.SeekBar(this);
        seek.setMax(72); // 0..72 dp
        seek.setProgress(value[0]);
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                value[0] = progress;
                label.setText("Bottom chin height: " + value[0] + " dp");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                prefs.edit().putInt("chin_dp", value[0]).apply();
            }
        });
        wrap.addView(seek);

        TextView hint = new TextView(this);
        hint.setText("Set to 0 for minimum height. Turn on \"Add system nav-bar inset\" only if keys are hidden behind the gesture/nav bar.");
        hint.setTextSize(13);
        hint.setPadding(0, dp(4), 0, 0);
        wrap.addView(hint);
        return wrap;
    }

    private LinearLayout rowHeightControl(SharedPreferences prefs) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(10), 0, dp(6));
        final TextView label = new TextView(this);
        final int[] value = {prefs.getInt("row_height_dp", 52)};
        label.setText("Key row height: " + value[0] + " dp (lower = less tall keyboard)");
        label.setTextSize(15);
        wrap.addView(label);
        android.widget.SeekBar seek = new android.widget.SeekBar(this);
        seek.setMax(70);
        seek.setProgress(value[0]);
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                int v = Math.max(40, progress);
                value[0] = v;
                label.setText("Key row height: " + value[0] + " dp (lower = less tall keyboard)");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                prefs.edit().putInt("row_height_dp", value[0]).apply();
            }
        });
        wrap.addView(seek);
        return wrap;
    }

    private LinearLayout layoutStyleControl(SharedPreferences prefs) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(6), 0, dp(6));
        TextView label = new TextView(this);
        label.setText("Keyboard layout");
        label.setTextSize(15);
        wrap.addView(label);

        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        android.widget.RadioButton classic = new android.widget.RadioButton(this);
        classic.setText("Classic (Gboard-like, staggered)");
        android.widget.RadioButton precision = new android.widget.RadioButton(this);
        precision.setText("Precision (iOS-style, number row + globe)");
        rg.addView(classic);
        rg.addView(precision);

        String mode = prefs.getString("layout_style", "classic");
        if ("precision".equals(mode)) precision.setChecked(true); else classic.setChecked(true);

        rg.setOnCheckedChangeListener((group, checkedId) -> {
            String v = (checkedId == precision.getId()) ? "precision" : "classic";
            prefs.edit().putString("layout_style", v).apply();
        });
        wrap.addView(rg);
        return wrap;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
