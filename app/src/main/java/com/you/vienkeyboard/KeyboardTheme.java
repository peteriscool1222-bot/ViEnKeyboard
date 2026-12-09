package com.you.vienkeyboard;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;

public class KeyboardTheme {
    public final boolean dark;
    public final int keyboardBg;
    public final int keyBg;
    public final int keyBgPressed;
    public final int fnKeyBg;
    public final int fnKeyBgPressed;
    public final int enterBg;
    public final int enterBgPressed;
    public final int keyText;
    public final int fnKeyText;
    public final int hintText;
    public final int popupBg;
    public final int popupText;
    public final int popupStroke;
    public final int suggestionBarBg;
    public final int suggestionText;
    public final int suggestionAccent;

    private KeyboardTheme(boolean dark) {
        this.dark = dark;
        if (dark) {
            keyboardBg = Color.parseColor("#1B1E23");
            keyBg = Color.parseColor("#3A3F47");
            keyBgPressed = Color.parseColor("#525863");
            fnKeyBg = Color.parseColor("#2C3038");
            fnKeyBgPressed = Color.parseColor("#444952");
            enterBg = Color.parseColor("#4A8CFF");
            enterBgPressed = Color.parseColor("#6AA3FF");
            keyText = Color.parseColor("#F1F1F1");
            fnKeyText = Color.parseColor("#D7D9DD");
            hintText = Color.parseColor("#9AA0A6");
            popupBg = Color.parseColor("#3A3F47");
            popupText = Color.parseColor("#FFFFFF");
            popupStroke = Color.parseColor("#5A5F69");
            suggestionBarBg = Color.parseColor("#20242A");
            suggestionText = Color.parseColor("#E8EAED");
            suggestionAccent = Color.parseColor("#8AB4F8");
        } else {
            keyboardBg = Color.parseColor("#D1D5DB");
            keyBg = Color.parseColor("#FFFFFF");
            keyBgPressed = Color.parseColor("#E6E8EB");
            fnKeyBg = Color.parseColor("#ADB3BC");
            fnKeyBgPressed = Color.parseColor("#9AA1AB");
            enterBg = Color.parseColor("#1A73E8");
            enterBgPressed = Color.parseColor("#4A90F2");
            keyText = Color.parseColor("#1F1F1F");
            fnKeyText = Color.parseColor("#2E3136");
            hintText = Color.parseColor("#6B7280");
            popupBg = Color.parseColor("#FFFFFF");
            popupText = Color.parseColor("#1F1F1F");
            popupStroke = Color.parseColor("#C5CAD1");
            suggestionBarBg = Color.parseColor("#E4E7EB");
            suggestionText = Color.parseColor("#202124");
            suggestionAccent = Color.parseColor("#1A73E8");
        }
    }

    public static KeyboardTheme from(Context ctx) {
        boolean night = (ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return new KeyboardTheme(night);
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public StateListDrawable keyDrawable(Context ctx, boolean fn, boolean enter) {
        return keyDrawable(ctx, fn, enter, 6f);
    }

    public StateListDrawable keyDrawable(Context ctx, boolean fn, boolean enter, float radiusDp) {
        int normal = enter ? enterBg : (fn ? fnKeyBg : keyBg);
        int pressed = enter ? enterBgPressed : (fn ? fnKeyBgPressed : keyBgPressed);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(ctx, pressed, radiusDp));
        s.addState(new int[]{}, round(ctx, normal, radiusDp));
        return s;
    }

    public GradientDrawable round(Context ctx, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }
}
