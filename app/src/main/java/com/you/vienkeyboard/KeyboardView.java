package com.you.vienkeyboard;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gboard-like keyboard view: renders rows/keys, handles tap/long-press/repeat/backspace-swipe,
 * shows key preview popup. This replaces the old decompiled View.
 */
public class KeyboardView extends LinearLayout {

    public interface Listener {
        void onKey(String key);
        void onBackspace();
        void onDeleteWord();
        void onEnter();
        void onSpace();
        void onShift();
        void onSymbols();
        void onSwitchLang();
        void onEmoji();
        void onClipboard();
        void onMoveCursor(int deltaChars); // for space swipe
        void onLongPressKey(String key, View anchor); // for accents popup
    }

    public static class KeyDef {
        public final String label;     // shown
        public final String value;     // sent (null = special)
        public final float weight;
        public final boolean functional;
        public final String hint;      // small hint (e.g. long-press symbol)
        public final String longPress; // long-press output
        public KeyDef(String label, String value, float weight, boolean functional, String hint, String longPress) {
            this.label = label; this.value = value; this.weight = weight; this.functional = functional;
            this.hint = hint; this.longPress = longPress;
        }
        public static KeyDef ch(String c) { return new KeyDef(c, c, 1f, false, null, null); }
        public static KeyDef ch(String c, String hint, String longPress) { return new KeyDef(c, c, 1f, false, hint, longPress); }
        public static KeyDef fn(String label, String value, float weight) { return new KeyDef(label, value, weight, true, null, null); }
    }

    private final Listener listener;
    private KeyboardTheme theme;
    private final List<List<KeyDef>> rows = new ArrayList<>();
    private final List<LinearLayout> rowViews = new ArrayList<>();
    private final Map<String, TextView> keyViews = new HashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean shiftOn;
    private boolean capsLock;
    private boolean symbolsMode; // showing ?123
    private boolean symbols2Mode;

    // popup preview
    private PopupWindow previewPopup;
    private TextView previewText;

    // backspace repeat
    private boolean backspaceHeld = false;
    private float backspaceDownX = 0f;
    private boolean backspaceWordDeleted = false;
    private final Runnable backspaceRepeat = new Runnable() {
        @Override public void run() {
            if (!backspaceHeld) return;
            if (!backspaceWordDeleted) {
                listener.onBackspace();
                handler.postDelayed(this, 65);
            }
        }
    };

    // space swipe
    private float spaceDownX = 0f;
    private boolean spaceSwiping = false;
    private int spaceSwipeSteps = 0;

    // long press
    private Runnable pendingLongPress;
    private boolean longPressFired = false;

    public KeyboardView(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        this.theme = KeyboardTheme.from(ctx);
        setOrientation(VERTICAL);
        int padH = dp(4);
        setPadding(padH, dp(8), padH, dp(4));
        setBackgroundColor(theme.keyboardBg);
        setClipToPadding(false);
        setClipChildren(false);
    }

    public void setTheme(KeyboardTheme t) { this.theme = t; setBackgroundColor(t.keyboardBg); rebuild(); }

    public void setShiftState(boolean shiftOn, boolean capsLock) {
        this.shiftOn = shiftOn;
        this.capsLock = capsLock;
        updateShiftLabel();
        updateLetterCase();
    }

    public boolean isShiftOn() { return shiftOn; }
    public boolean isCapsLock() { return capsLock; }
    public boolean isSymbolsMode() { return symbolsMode; }
    public boolean isSymbols2Mode() { return symbols2Mode; }

    public void showLetters() { symbolsMode = false; symbols2Mode = false; buildLetterRows(); rebuild(); }

    private boolean isPrecisionLayout() {
        return "precision".equals(getContext().getSharedPreferences("vien_prefs", Context.MODE_PRIVATE).getString("layout_style", "classic"));
    }
    public void showSymbols1() { symbolsMode = true; symbols2Mode = false; buildSymbolRows(); rebuild(); }
    public void showSymbols2() { symbolsMode = true; symbols2Mode = true; buildSymbol2Rows(); rebuild(); }

    private void buildLetterRows() {
        rows.clear();
        boolean precision = isPrecisionLayout();

        String[] r1 = {"q","w","e","r","t","y","u","i","o","p"};
        String[] h1 = {"1","2","3","4","5","6","7","8","9","0"};

        if (precision) {
            // Dedicated number row (like provided Precision layout)
            List<KeyDef> num = new ArrayList<>();
            for (String n : "1234567890".split("")) num.add(KeyDef.ch(n));
            rows.add(num);
        }

        List<KeyDef> row1 = new ArrayList<>();
        for (int i=0;i<r1.length;i++) {
            if (precision) row1.add(KeyDef.ch(r1[i]));
            else row1.add(KeyDef.ch(r1[i], h1[i], r1[i]));
        }
        rows.add(row1);

        String[] r2 = {"a","s","d","f","g","h","j","k","l"};
        List<KeyDef> row2 = new ArrayList<>();
        for (String c : r2) row2.add(KeyDef.ch(c));
        rows.add(row2);

        String[] r3 = {"z","x","c","v","b","n","m"};
        List<KeyDef> row3 = new ArrayList<>();
        row3.add(KeyDef.fn(shiftOn ? (capsLock ? "⇪" : "⇧") : "⇧", "SHIFT", 1.5f));
        for (String c : r3) row3.add(KeyDef.ch(c));
        row3.add(KeyDef.fn("⌫", "BACK", 1.5f));
        rows.add(row3);

        List<KeyDef> row4 = new ArrayList<>();
        if (precision) {
            // iOS Precision layout: .?123  🌐  ,  space  .  ↵
            row4.add(KeyDef.fn(".?123", "SYM", 1.45f));
            row4.add(KeyDef.fn("🌐", "LANG", 1.0f));
            row4.add(KeyDef.fn(",", ",", 1.0f));
            row4.add(KeyDef.fn("space", "SPACE", 4.0f));
            row4.add(KeyDef.fn(".", ".", 1.0f));
            row4.add(KeyDef.fn("↵", "ENTER", 1.45f));
        } else {
            row4.add(KeyDef.fn("?123", "SYM", 1.4f));
            row4.add(KeyDef.fn(",", ",", 1.0f));
            row4.add(KeyDef.fn("🌐", "LANG", 0.9f));
            row4.add(KeyDef.fn("space", "SPACE", 5.2f));
            row4.add(KeyDef.fn(".", ".", 1.0f));
            row4.add(KeyDef.fn("⏎", "ENTER", 1.6f));
        }
        rows.add(row4);
    }

    private void buildSymbolRows() {
        rows.clear();
        rows.add(rowOfChars("1234567890"));
        rows.add(rowOfChars("@#$_&-+()/"));
        List<KeyDef> row3 = new ArrayList<>();
        row3.add(KeyDef.fn("=\\<", "SYM2", 1.5f));
        for (char c : "*\"':;!?".toCharArray()) row3.add(KeyDef.ch(String.valueOf(c)));
        row3.add(KeyDef.fn("⌫", "BACK", 1.5f));
        rows.add(row3);
        rows.add(bottomRow("ABC"));
    }

    private void buildSymbol2Rows() {
        rows.clear();
        rows.add(rowOfChars("~`|•√π÷×§∆"));
        rows.add(rowOfChars("£¢€¥^°={}\\"));
        List<KeyDef> row3 = new ArrayList<>();
        row3.add(KeyDef.fn("?123", "SYM1", 1.5f));
        for (char c : "%©®™✓[]".toCharArray()) row3.add(KeyDef.ch(String.valueOf(c)));
        row3.add(KeyDef.fn("⌫", "BACK", 1.5f));
        rows.add(row3);
        rows.add(bottomRow("ABC"));
    }

    private List<KeyDef> rowOfChars(String s) {
        List<KeyDef> r = new ArrayList<>();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            r.add(KeyDef.ch(ch));
            i += Character.charCount(cp);
        }
        return r;
    }

    private List<KeyDef> bottomRow(String abcLabel) {
        List<KeyDef> row4 = new ArrayList<>();
        row4.add(KeyDef.fn(abcLabel, "ABC", 1.4f));
        row4.add(KeyDef.fn(",", ",", 1.0f));
        row4.add(KeyDef.fn("space", "SPACE", 5.6f));
        row4.add(KeyDef.fn(".", ".", 1.0f));
        row4.add(KeyDef.fn("⏎", "ENTER", 1.6f));
        return row4;
    }

    public void rebuild() {
        removeAllViews();
        rowViews.clear();
        keyViews.clear();
        // Adjustable height (dp per row). Default 52dp.
        android.content.SharedPreferences prefs = getContext().getSharedPreferences("vien_prefs", Context.MODE_PRIVATE);
        int rowDp = prefs.getInt("row_height_dp", 52);
        if (rowDp < 40) rowDp = 40;
        if (rowDp > 70) rowDp = 70;
        int rowH = dp(rowDp);
        boolean perfFast = fastPerf();
        int gapH = dp(perfFast ? 4 : 5);
        int gapV = dp(perfFast ? 4 : 5);
        boolean precision = isPrecisionLayout();

        for (int r = 0; r < rows.size(); r++) {
            List<KeyDef> row = rows.get(r);
            LinearLayout rowLayout = new LinearLayout(getContext());
            rowLayout.setOrientation(HORIZONTAL);
            rowLayout.setClipChildren(false);
            rowLayout.setClipToPadding(false);
            // Side insets (precision uses straight rows like the provided HTML)
            float sideInsetDp = 0f;
            if (!symbolsMode && !symbols2Mode && !precision) {
                if (r == 1) sideInsetDp = 14f; // ASDF row indented
            }
            int sideInset = dp(sideInsetDp);
            rowLayout.setPadding(sideInset, 0, sideInset, 0);

            boolean numberRow = precision && !symbolsMode && !symbols2Mode && r == 0;
            int thisRowH = numberRow ? Math.max(dp(40), (int) (rowH * 0.82f)) : rowH;
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, thisRowH);
            rlp.bottomMargin = (r == rows.size() - 1) ? 0 : gapV;
            rowLayout.setLayoutParams(rlp);

            for (KeyDef k : row) {
                View keyView = makeKeyView(k, rowH);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, k.weight);
                lp.leftMargin = gapH / 2;
                lp.rightMargin = gapH / 2;
                keyView.setLayoutParams(lp);
                rowLayout.addView(keyView);
            }
            addView(rowLayout);
            rowViews.add(rowLayout);
        }
        updateLetterCase();
        updateShiftLabel();
    }

    private View makeKeyView(KeyDef k, int rowH) {
        FrameLayout wrap = new FrameLayout(getContext());
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);

        TextView tv = new TextView(getContext());
        tv.setText(k.label);
        tv.setGravity(Gravity.CENTER);
        boolean enter = "ENTER".equals(k.value);
        boolean space = "SPACE".equals(k.value);
        float textSp = "EMOJI".equals(k.value) ? 20f : (k.functional ? (space ? 15 : 17) : 21);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        tv.setTypeface(Typeface.create("sans-serif", (!k.functional || enter) ? Typeface.NORMAL : Typeface.NORMAL));
        tv.setTextColor(enter ? 0xFFFFFFFF : (k.functional ? theme.fnKeyText : theme.keyText));
        tv.setBackground(theme.keyDrawable(getContext(), k.functional && !enter, enter, k.functional ? 8f : 7f));
        tv.setPadding(0, dp(2), 0, dp(2));
        tv.setClickable(true);
        tv.setFocusable(false);
        tv.setFocusableInTouchMode(false);
        tv.setSoundEffectsEnabled(false);
        tv.setHapticFeedbackEnabled(true); // allow system haptic path; we also trigger manually
        wrap.addView(tv, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // hint (e.g. number hint on top row)
        if (k.hint != null && !symbolsMode && !symbols2Mode) {
            TextView hint = new TextView(getContext());
            hint.setText(k.hint);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            hint.setTextColor(theme.hintText);
            hint.setGravity(Gravity.END | Gravity.TOP);
            hint.setPadding(0, dp(2), dp(6), 0);
            hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            wrap.addView(hint, hlp);
        }

        attachTouch(tv, k);
        keyViews.put(k.value != null ? k.value : k.label, tv);
        // also map letters by label for case updates
        if (!k.functional) keyViews.put("letter:" + k.label.toLowerCase(), tv);
        return wrap;
    }

    private void attachTouch(TextView tv, KeyDef k) {
        tv.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    longPressFired = false;
                    if (fastPerf()) {
                        v.animate().cancel();
                        v.setScaleX(0.96f);
                        v.setScaleY(0.96f);
                    }
                    haptic(v, HapticFeedbackConstants.KEYBOARD_TAP);
                    showPreview(tv, k);

                    if ("BACK".equals(k.value)) {
                        backspaceHeld = true;
                        backspaceDownX = ev.getRawX();
                        backspaceWordDeleted = false;
                        handler.postDelayed(backspaceRepeat, 420);
                        // fire first delete immediately for responsiveness
                        listener.onBackspace();
                    } else {
                        backspaceHeld = false;
                        // Send normal keys on DOWN for lower perceived latency.
                        // Exclude long-press/gesture keys.
                        boolean longPressKey = "SHIFT".equals(k.value) || "SPACE".equals(k.value)
                                || (!k.functional && k.value != null && k.value.length() == 1 && Character.isLetter(k.value.charAt(0)))
                                || (!k.functional && k.longPress != null);
                        if (!longPressKey && !"SYM".equals(k.value) && !"SYM1".equals(k.value) && !"SYM2".equals(k.value) && !"ABC".equals(k.value)
                                && !"LANG".equals(k.value) && !"EMOJI".equals(k.value) && !"CLIP".equals(k.value)) {
                            // letters, punctuation, enter
                            handleKeyTap(k);
                        }
                    }

                    if ("SPACE".equals(k.value)) {
                        spaceDownX = ev.getRawX();
                        spaceSwiping = false;
                        spaceSwipeSteps = 0;
                    }

                    // long press (shift => caps lock, letters => accents handled by IME/popup)
                    if (pendingLongPress != null) handler.removeCallbacks(pendingLongPress);
                    pendingLongPress = () -> {
                        longPressFired = true;
                        if ("SHIFT".equals(k.value)) {
                            capsLock = !capsLock;
                            shiftOn = capsLock;
                            updateShiftLabel();
                            updateLetterCase();
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                            listener.onShift(); // notify (IME will sync)
                        } else if ("SPACE".equals(k.value)) {
                            // long-press space = switch lang
                            listener.onSwitchLang();
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                        } else if (!k.functional && k.longPress != null) {
                            // number hint long press
                            listener.onKey(k.longPress);
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                            dismissPreview();
                        } else if ("EMOJI".equals(k.value)) {
                            // long-press emoji key opens clipboard
                            listener.onClipboard();
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                        } else if (!k.functional && k.value != null && k.value.length() == 1 && Character.isLetter(k.value.charAt(0))) {
                            // accent popup
                            dismissPreview();
                            listener.onLongPressKey(k.value, tv);
                            haptic(v, HapticFeedbackConstants.LONG_PRESS);
                        }
                    };
                    // no long press timer for plain letter fast path? keep for accents
                    handler.postDelayed(pendingLongPress, fastPerf() ? 300 : 350);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if ("BACK".equals(k.value) && backspaceHeld) {
                        float dx = ev.getRawX() - backspaceDownX;
                        if (dx < -dp(40) && !backspaceWordDeleted) {
                            // slide left to delete word
                            backspaceWordDeleted = true;
                            handler.removeCallbacks(backspaceRepeat);
                            listener.onDeleteWord();
                            haptic(v, HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                    }
                    if ("SPACE".equals(k.value)) {
                        float dx = ev.getRawX() - spaceDownX;
                        int steps = (int) (dx / dp(14)); // ~1 char per 14dp
                        if (Math.abs(steps - spaceSwipeSteps) >= 1) {
                            int delta = steps - spaceSwipeSteps;
                            spaceSwipeSteps = steps;
                            spaceSwiping = true;
                            haptic(v, HapticFeedbackConstants.TEXT_HANDLE_MOVE);
                            listener.onMoveCursor(delta);
                        }
                    }
                    // cancel long press if finger moved far
                    if (Math.abs(ev.getX()) > v.getWidth() * 1.5f || ev.getY() < -dp(60) || ev.getY() > v.getHeight() + dp(60)) {
                        if (pendingLongPress != null) handler.removeCallbacks(pendingLongPress);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    if (fastPerf()) {
                        v.animate().cancel();
                        v.animate().scaleX(1f).scaleY(1f).setDuration(80).start();
                    } else {
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                    if (pendingLongPress != null) handler.removeCallbacks(pendingLongPress);
                    handler.removeCallbacks(backspaceRepeat);
                    backspaceHeld = false;

                    if (action == MotionEvent.ACTION_CANCEL) { dismissPreview(); return true; }
                    if (longPressFired) { dismissPreview(); return true; }
                    if ("BACK".equals(k.value) && backspaceWordDeleted) { dismissPreview(); return true; }
                    if ("SPACE".equals(k.value) && spaceSwiping) { dismissPreview(); return true; }

                    // Keys that were NOT sent on ACTION_DOWN (gestures/long-press/special) are sent here.
                    boolean sentOnDown = false;
                    if ("BACK".equals(k.value)) {
                        sentOnDown = true; // already sent once on down
                    } else {
                        boolean longPressKey = "SHIFT".equals(k.value) || "SPACE".equals(k.value)
                                || (!k.functional && k.value != null && k.value.length() == 1 && Character.isLetter(k.value.charAt(0)))
                                || (!k.functional && k.longPress != null);
                        if (!longPressKey && !"SYM".equals(k.value) && !"SYM1".equals(k.value) && !"SYM2".equals(k.value) && !"ABC".equals(k.value)
                                && !"LANG".equals(k.value) && !"EMOJI".equals(k.value) && !"CLIP".equals(k.value)) {
                            sentOnDown = true; // letter/punct/enter sent on down
                        }
                    }
                    if (!sentOnDown) {
                        handleKeyTap(k);
                    }
                    dismissPreview();
                    return true;
            }
            return false;
        });
    }

    private void handleKeyTap(KeyDef k) {
        if (k.value == null) return;
        // Fast path for normal character keys (most common) to reduce per-tap overhead.
        if (!k.functional) {
            String out = k.value;
            if (out.length() == 1 && Character.isLetter(out.charAt(0)) && (shiftOn || capsLock)) {
                out = out.toUpperCase();
            }
            listener.onKey(out);
            if (shiftOn && !capsLock) {
                shiftOn = false;
                updateShiftLabel();
                updateLetterCase();
                // IME keeps composing capitalization itself; avoid extra callback.
            }
            return;
        }

        switch (k.value) {
            case "SHIFT":
                if (capsLock) {
                    capsLock = false; shiftOn = false;
                } else if (shiftOn) {
                    // second tap -> caps lock
                    capsLock = true; shiftOn = true;
                } else {
                    shiftOn = true;
                }
                updateShiftLabel();
                updateLetterCase();
                listener.onShift();
                break;
            case "BACK":
                listener.onBackspace();
                break;
            case "ENTER":
                listener.onEnter();
                break;
            case "SPACE":
                listener.onSpace();
                break;
            case "SYM":
                showSymbols1();
                listener.onSymbols();
                break;
            case "SYM1":
                showSymbols1();
                listener.onSymbols();
                break;
            case "SYM2":
                showSymbols2();
                listener.onSymbols();
                break;
            case "ABC":
                showLetters();
                listener.onSymbols();
                break;
            case "LANG":
                listener.onSwitchLang();
                break;
            case "EMOJI":
                listener.onEmoji();
                break;
            case "CLIP":
                listener.onClipboard();
                break;
            default:
                // punctuation functional keys like comma/dot
                listener.onKey(k.value);
                break;
        }
    }

    private void updateShiftLabel() {
        TextView tv = keyViews.get("SHIFT");
        if (tv != null) {
            tv.setText(capsLock ? "⇪" : (shiftOn ? "⇧" : "⇧"));
            tv.setTextColor(capsLock || shiftOn ? theme.suggestionAccent : theme.fnKeyText);
        }
    }

    private void updateLetterCase() {
        boolean upper = shiftOn || capsLock;
        for (Map.Entry<String, TextView> e : keyViews.entrySet()) {
            if (e.getKey().startsWith("letter:")) {
                String l = e.getKey().substring("letter:".length());
                e.getValue().setText(upper ? l.toUpperCase() : l);
            }
        }
    }

    private void showPreview(TextView anchor, KeyDef k) {
        // Popup can feel sluggish on some devices; allow disabling.
        if (!getContext().getSharedPreferences("vien_prefs", Context.MODE_PRIVATE).getBoolean("key_popup", false)) {
            dismissPreview();
            return;
        }
        if (k.value == null) { dismissPreview(); return; }
        boolean isSingleChar = k.value.length() == 1;
        boolean isPunct = k.value.equals(",") || k.value.equals(".") || k.value.equals("?") || k.value.equals("!")
                || k.value.equals("'") || k.value.equals("\"") || k.value.equals("-") || k.value.equals(":")
                || k.value.equals(";") || k.value.equals("(") || k.value.equals(")") || k.value.equals("/")
                || k.value.equals("@") || k.value.equals("#") || k.value.equals("$") || k.value.equals("_")
                || k.value.equals("&") || k.value.equals("+") || k.value.equals("*") || k.value.equals("=")
                || k.value.equals("%");
        boolean show = isSingleChar && (!k.functional || isPunct);
        if (!show) {
            dismissPreview();
            return;
        }
        if (previewPopup == null) {
            previewText = new TextView(getContext());
            previewText.setGravity(Gravity.CENTER);
            previewText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
            previewText.setTypeface(Typeface.DEFAULT_BOLD);
            previewPopup = new PopupWindow(previewText, dp(56), dp(64), false);
            previewPopup.setClippingEnabled(false);
        }
        previewText.setTextColor(theme.popupText);
        previewText.setBackground(theme.round(getContext(), theme.popupBg, 10f));
        String label = k.value;
        if (!k.functional && label.length() == 1 && Character.isLetter(label.charAt(0)) && (shiftOn || capsLock)) {
            label = label.toUpperCase();
        }
        previewText.setText(label);
        if (previewPopup.isShowing()) previewPopup.dismiss();
        try {
            previewPopup.showAsDropDown(anchor, (anchor.getWidth() - dp(56)) / 2, -anchor.getHeight() - dp(70));
        } catch (Exception ignored) {}
    }

    private void dismissPreview() {
        if (previewPopup != null && previewPopup.isShowing()) previewPopup.dismiss();
    }

    public void showAccentPopup(View anchor, String baseChar, final AccentCallback cb) {
        String[] accents = getAccentsFor(baseChar);
        if (accents == null || accents.length == 0) return;
        LinearLayout ll = new LinearLayout(getContext());
        ll.setOrientation(HORIZONTAL);
        ll.setBackground(theme.round(getContext(), theme.popupBg, 10f));
        int pad = dp(4);
        ll.setPadding(pad, pad, pad, pad);
        PopupWindow pw = new PopupWindow(ll, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, true);
        pw.setClippingEnabled(false);
        pw.setElevation(dp(4));
        for (final String a : accents) {
            TextView tv = new TextView(getContext());
            tv.setText(a);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
            tv.setTextColor(theme.popupText);
            tv.setGravity(Gravity.CENTER);
            tv.setMinWidth(dp(40));
            tv.setPadding(dp(8), dp(10), dp(8), dp(10));
            tv.setOnClickListener(v -> { cb.onPick(a); pw.dismiss(); });
            ll.addView(tv);
        }
        pw.showAsDropDown(anchor, 0, -anchor.getHeight() - dp(70));
    }

    public interface AccentCallback { void onPick(String s); }

    private String[] getAccentsFor(String base) {
        char c = base.toLowerCase().charAt(0);
        boolean up = shiftOn || capsLock;
        String[] r;
        switch (c) {
            case 'a': r = new String[]{"à","á","ả","ã","ạ","ă","â"}; break;
            case 'e': r = new String[]{"è","é","ẻ","ẽ","ẹ","ê"}; break;
            case 'i': r = new String[]{"ì","í","ỉ","ĩ","ị"}; break;
            case 'o': r = new String[]{"ò","ó","ỏ","õ","ọ","ô","ơ"}; break;
            case 'u': r = new String[]{"ù","ú","ủ","ũ","ụ","ư"}; break;
            case 'y': r = new String[]{"ỳ","ý","ỷ","ỹ","ỵ"}; break;
            case 'd': r = new String[]{"đ"}; break;
            case 's': r = new String[]{"ś","š"}; break;
            case 'n': r = new String[]{"ñ","ń"}; break;
            case 'c': r = new String[]{"ç","ć"}; break;
            default: return null;
        }
        if (up) {
            String[] u = new String[r.length];
            for (int i=0;i<r.length;i++) u[i] = TelexEngine.toUpperStr(r[i]);
            return u;
        }
        return r;
    }

    private boolean hapticsEnabled() {
        return getContext().getSharedPreferences("vien_prefs", Context.MODE_PRIVATE).getBoolean("haptics", true);
    }

    private boolean fastPerf() {
        return getContext().getSharedPreferences("vien_prefs", Context.MODE_PRIVATE).getBoolean("perf_fast", true);
    }

    private void haptic(View v, int type) {
        if (!hapticsEnabled()) return;
        boolean performed = false;
        if (v != null) {
            // Ignore view setting because some key views may have it disabled by platform/theme,
            // but still respect the user's in-app toggle. FLAG_IGNORE_GLOBAL_SETTING is NOT used.
            performed = v.performHapticFeedback(type, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
            if (!performed) {
                performed = v.performHapticFeedback(type);
            }
        }
        if (!performed) {
            vibrateFallback(type);
        }
    }

    private void vibrateFallback(int type) {
        try {
            android.os.Vibrator vib;
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                android.os.VibratorManager vm = (android.os.VibratorManager) getContext().getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vib = vm != null ? vm.getDefaultVibrator() : null;
            } else {
                vib = (android.os.Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vib == null || !vib.hasVibrator()) return;
            boolean light = fastPerf();
            long ms = (type == HapticFeedbackConstants.LONG_PRESS) ? (light ? 18L : 25L) : (light ? 5L : 8L);
            int amp = (type == HapticFeedbackConstants.LONG_PRESS) ? (light ? 120 : 180) : (light ? 60 : 90);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                vib.vibrate(android.os.VibrationEffect.createOneShot(ms, amp));
            } else {
                // deprecated but fine for fallback on old devices
                vib.vibrate(ms);
            }
        } catch (Throwable ignored) {
            // no-op: haptics are best-effort
        }
    }

    private boolean willShowPreview(KeyDef k) {
        if (k.value == null) return false;
        boolean isSingleChar = k.value.length() == 1;
        boolean isPunct = k.value.equals(",") || k.value.equals(".") || k.value.equals("?") || k.value.equals("!")
                || k.value.equals("'") || k.value.equals("\"") || k.value.equals("-") || k.value.equals(":")
                || k.value.equals(";") || k.value.equals("(") || k.value.equals(")") || k.value.equals("/")
                || k.value.equals("@") || k.value.equals("#") || k.value.equals("$") || k.value.equals("_")
                || k.value.equals("&") || k.value.equals("+") || k.value.equals("*") || k.value.equals("=")
                || k.value.equals("%");
        return isSingleChar && (!k.functional || isPunct);
    }

    private int dp(float v) { return KeyboardTheme.dp(getContext(), v); }
}
