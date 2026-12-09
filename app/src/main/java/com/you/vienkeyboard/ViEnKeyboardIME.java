package com.you.vienkeyboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public class ViEnKeyboardIME extends InputMethodService implements KeyboardView.Listener {

    private KeyboardView keyboardView;
    private LinearLayout root;
    private TextView suggestionLeft;
    private TextView suggestionMid;
    private TextView suggestionRight;
    private TextView modeIndicator;
    private View emojiPanel;
    private View clipboardPanel;
    private LinearLayout clipboardList;
    private LinearLayout topBar;

    private final StringBuilder composing = new StringBuilder();
    private boolean vietnameseMode = true; // default VI
    private boolean autoCapitalize = true;
    private boolean autoCorrectEnabled = true;
    private boolean shiftArmed = false; // one-shot shift
    private boolean capsLock = false;

    // for double-space-to-period
    private long lastSpaceTime = 0;
    private boolean lastWasAutoPeriod = false;

    // for autocorrect undo
    private String lastAutoCorrectOriginal = null;
    private String lastAutoCorrectReplacement = null;
    private boolean justAutoCorrected = false;

    // guard for our own selection changes
    private boolean ownEdit = false;
    private long lastEditTime = 0;

    // whether current composing word should start with a capital letter
    private boolean composingCapitalized = false;
    // last string we emitted for the current composing word (used by underline-less mode)
    private String lastComposingOutput = "";

    private SharedPreferences prefs;
    private KeyboardTheme theme;
    private int lastNavBottom = 0;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private ClipboardManager clipboardManager;
    private ClipboardManager.OnPrimaryClipChangedListener clipListener;
    private final List<String> clipHistory = new ArrayList<>();
    private final Runnable clipboardRefreshRunnable = new Runnable() {
        @Override public void run() {
            if (clipboardPanel != null && clipboardPanel.getVisibility() == View.VISIBLE) {
                refreshClipboardPanel();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("vien_prefs", MODE_PRIVATE);
        vietnameseMode = prefs.getBoolean("vi_mode", true);
        autoCorrectEnabled = prefs.getBoolean("autocorrect", true);
        autoCapitalize = prefs.getBoolean("auto_cap", true);
        theme = KeyboardTheme.from(this);
        loadClipHistory();
    }

    @Override
    public View onCreateInputView() {
        theme = KeyboardTheme.from(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.keyboardBg);

        // Bottom "chin" (user-adjustable). We also read nav inset for reference but
        // do NOT force-add it, because on many devices it makes the keyboard too tall.
        applyChin();
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars());
            androidx.core.graphics.Insets sys = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemGestures());
            lastNavBottom = Math.max(nav.bottom, sys.bottom);
            applyChin();
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);

        if (prefListener == null) {
            prefListener = (sharedPreferences, key) -> {
                if ("chin_dp".equals(key) || "chin_add_nav_inset".equals(key)) {
                    applyChin();
                } else if ("row_height_dp".equals(key) || "layout_style".equals(key)) {
                    if (keyboardView != null) { keyboardView.showLetters(); applyShiftToKeyboard(); }
                } else if ("vi_mode".equals(key)) {
                    vietnameseMode = sharedPreferences.getBoolean("vi_mode", true);
                    updateModeIndicator();
                } else if ("auto_cap".equals(key)) {
                    autoCapitalize = sharedPreferences.getBoolean("auto_cap", true);
                } else if ("autocorrect".equals(key)) {
                    autoCorrectEnabled = sharedPreferences.getBoolean("autocorrect", true);
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(prefListener);
        }

        // suggestion / top bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(theme.suggestionBarBg);
        topBar.setPadding(dp(10), dp(6), dp(10), dp(6));

        modeIndicator = makeTopBtn(vietnameseMode ? "VI" : "EN");
        modeIndicator.setTextColor(theme.suggestionAccent);
        modeIndicator.setOnClickListener(v -> toggleLanguage());

        suggestionLeft = makeTopBtn("📋");
        suggestionLeft.setOnClickListener(v -> showClipboardPanel());

        suggestionMid = makeTopBtn("😀");
        suggestionMid.setOnClickListener(v -> showEmojiPanel());

        suggestionRight = makeTopBtn("⚙");
        suggestionRight.setOnClickListener(v -> openSettings());

        topBar.addView(modeIndicator, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(suggestionLeft, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(suggestionMid, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(suggestionRight, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(topBar);

        keyboardView = new KeyboardView(this, this);
        keyboardView.showLetters();
        root.addView(keyboardView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildPanels();

        clipboardManager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        // Intentionally no global clipboard listener: background capture is noisy/buggy on some devices.
        // Clipboard is read only when the user opens the clipboard panel.

        applyShiftToKeyboard();
        return root;
    }

    private void buildPanels() {
        emojiPanel = buildEmojiPanel();
        clipboardPanel = buildClipboardPanel();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(clipboardPanel, lp);
        root.addView(emojiPanel, lp);
        emojiPanel.setVisibility(View.GONE);
        clipboardPanel.setVisibility(View.GONE);
    }

    private void showKeyboardPanel() {
        if (emojiPanel != null) emojiPanel.setVisibility(View.GONE);
        if (clipboardPanel != null) clipboardPanel.setVisibility(View.GONE);
        if (keyboardView != null) keyboardView.setVisibility(View.VISIBLE);
    }

    private void showEmojiPanel() {
        if (keyboardView != null) keyboardView.setVisibility(View.GONE);
        if (clipboardPanel != null) clipboardPanel.setVisibility(View.GONE);
        if (emojiPanel != null) emojiPanel.setVisibility(View.VISIBLE);
    }

    private void showClipboardPanel() {
        if (keyboardView != null) keyboardView.setVisibility(View.GONE);
        if (emojiPanel != null) emojiPanel.setVisibility(View.GONE);
        if (clipboardPanel != null) {
            // Read a couple times with a short delay: some apps update clipboard slightly after copy action.
            refreshClipboardPanel();
            clipboardPanel.setVisibility(View.VISIBLE);
            if (root != null) {
                root.removeCallbacks(clipboardRefreshRunnable);
                root.postDelayed(clipboardRefreshRunnable, 120);
                root.postDelayed(clipboardRefreshRunnable, 450);
            }
        }
    }

    private View buildEmojiPanel() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(theme.keyboardBg);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(6), dp(8), dp(4));

        TextView back = makeTopBtn("ABC");
        back.setTextColor(theme.suggestionAccent);
        back.setOnClickListener(v -> showKeyboardPanel());
        head.addView(back, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = makeTopBtn("Emoji");
        title.setTextColor(theme.suggestionText);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));

        TextView close = makeTopBtn("⌨");
        close.setTextColor(theme.suggestionAccent);
        close.setOnClickListener(v -> showKeyboardPanel());
        head.addView(close, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        wrap.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(6), dp(2), dp(6), dp(8));
        String[][] groups = new String[][] {
                {"😀","😁","😂","🤣","😃","😄","😅","😆","😉","😊","😋","😎","😍","😘","🙂","🙃","😐","😑","😶","😏"},
                {"😒","😓","😔","😕","😖","😗","😙","😚","😛","😜","😝","😞","😟","😠","😡","😢","😣","😤","😥","😦"},
                {"😧","😨","😩","😪","😫","😬","😭","😮","😯","😰","😱","😲","😳","😴","😵","😶","🙄","🤐","🤒","🤓"},
                {"🤔","🤕","🤖","🤗","🤘","🤙","🤚","🤛","🤜","🤝","🤞","🤟","🤠","🤡","🤢","🤣","🤤","🤥","🤧","🤨"},
                {"🥰","🥱","🥳","🥴","🥵","🥶","🥺","🦀","🦁","🦂","🦃","🦄","🦅","🦆","🦇","🦈","🦉","🦊","🦋","🦌"},
                {"👍","👎","👌","✌️","🤞","🤟","🤘","🤙","👈","👉","👆","👇","☝️","✋","🤚","🖐️","🖖","👋","🤝","🙏"},
                {"❤️","🧡","💛","💚","💙","💜","🖤","🤍","🤎","💔","❣️","💕","💞","💓","💗","💖","💘","💝","💟","♥️"},
                {"🔥","✨","⭐","🌟","💫","⚡","☀️","🌤️","⛅","🌥️","☁️","🌦️","🌧️","⛈️","🌩️","🌨️","❄️","☃️","⛄","🌬️"},
                {"🍎","🍊","🍋","🍌","🍉","🍇","🍓","🍒","🍑","🥭","🍍","🥥","🥝","🍅","🍆","🥑","🥦","🥬","🥒","🌶️"},
                {"🍔","🍟","🍕","🌭","🍿","🧂","🥓","🥚","🍳","🧇","🥞","🧈","🍞","🥐","🥖","🥨","🧀","🥗","🍝","🍜"},
                {"☕","🍵","🧃","🥤","🍶","🍺","🍻","🥂","🍷","🥃","🍸","🍹","🧉","🍾","🧊","🥄","🍴","🍽️","🥣","🥡"},
                {"🚗","🚕","🚙","🚌","🚎","🏎️","🚓","🚑","🚒","🚐","🚚","🚛","🚜","🛴","🚲","🛵","🏍️","🚨","🚔","🚍"},
                {"⚽","🏀","🏈","⚾","🥎","🎾","🏐","🏉","🥏","🎱","🪀","🏓","🏸","🏒","🏑","🥍","🏏","🥅","⛳","🏹"},
                {"🎉","🎊","🎈","🎁","🎂","🍰","🧁","🎄","🎃","🎆","🎇","🧨","✨","🎐","🎏","🎀","🎗️","🎟️","🎫","🎖️"}
        };
        for (String[] group : groups) {
            GridLayout grid = new GridLayout(this);
            grid.setColumnCount(10);
            for (String e : group) {
                TextView tv = new TextView(this);
                tv.setText(e);
                tv.setTextSize(24);
                tv.setGravity(android.view.Gravity.CENTER);
                tv.setPadding(dp(2), dp(6), dp(2), dp(6));
                tv.setOnClickListener(v -> {
                    insertText(e);
                    maybeAutoUnshift();
                });
                GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
                glp.width = 0;
                glp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
                glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                grid.addView(tv, glp);
            }
            content.addView(grid);
        }
        sv.addView(content);
        wrap.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)));
        return wrap;
    }

    private View buildClipboardPanel() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(theme.keyboardBg);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(6), dp(8), dp(4));

        TextView back = makeTopBtn("ABC");
        back.setTextColor(theme.suggestionAccent);
        back.setOnClickListener(v -> showKeyboardPanel());
        head.addView(back, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = makeTopBtn("Clipboard");
        title.setTextColor(theme.suggestionText);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f));

        TextView close = makeTopBtn("⌨");
        close.setTextColor(theme.suggestionAccent);
        close.setOnClickListener(v -> showKeyboardPanel());
        head.addView(close, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        wrap.addView(head);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(8), 0, dp(8), dp(6));

        TextView pasteNow = new TextView(this);
        pasteNow.setText("Paste current");
        pasteNow.setTextSize(14);
        pasteNow.setTextColor(theme.suggestionAccent);
        pasteNow.setGravity(android.view.Gravity.CENTER);
        pasteNow.setPadding(dp(10), dp(8), dp(10), dp(8));
        pasteNow.setBackground(theme.round(this, theme.keyBg, 8f));
        pasteNow.setOnClickListener(v -> {
            String t = readPrimaryClip();
            if (t != null && !t.isEmpty()) {
                recordClip(t);
                insertText(t);
                showKeyboardPanel();
            } else {
                refreshClipboardPanel();
            }
        });
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        a1.rightMargin = dp(6);
        actions.addView(pasteNow, a1);

        TextView clear = new TextView(this);
        clear.setText("Clear");
        clear.setTextSize(14);
        clear.setTextColor(theme.suggestionText);
        clear.setGravity(android.view.Gravity.CENTER);
        clear.setPadding(dp(10), dp(8), dp(10), dp(8));
        clear.setBackground(theme.round(this, theme.fnKeyBg, 8f));
        clear.setOnClickListener(v -> {
            clipHistory.clear();
            persistClipHistory();
            refreshClipboardPanel();
        });
        actions.addView(clear, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        wrap.addView(actions);

        ScrollView sv = new ScrollView(this);
        clipboardList = new LinearLayout(this);
        clipboardList.setOrientation(LinearLayout.VERTICAL);
        clipboardList.setPadding(dp(6), dp(2), dp(6), dp(8));
        sv.addView(clipboardList);
        wrap.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(220)));
        return wrap;
    }

    private void refreshClipboardPanel() {
        if (clipboardPanel == null || clipboardList == null) return;
        LinearLayout content = clipboardList;
        content.removeAllViews();

        String primary = readPrimaryClip();
        if (primary != null && !primary.isEmpty()) recordClip(primary);

        if (clipHistory.isEmpty()) {
            TextView empty = makeTopBtn("Clipboard is empty");
            empty.setTextColor(theme.suggestionText);
            content.addView(empty);
            return;
        }
        for (final String clip : clipHistory) {
            TextView row = new TextView(this);
            String preview = clip.replace("\n", " ").trim();
            if (preview.length() > 80) preview = preview.substring(0, 80) + "…";
            row.setText(preview);
            row.setTextSize(15);
            row.setTextColor(theme.suggestionText);
            row.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setBackground(theme.round(this, theme.keyBg, 8f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            row.setOnClickListener(x -> {
                insertText(clip);
                showKeyboardPanel();
            });
            content.addView(row, lp);
        }
    }

    private String readPrimaryClip() {
        try {
            ClipboardManager cm = clipboardManager != null ? clipboardManager : (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return null;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            ClipData.Item item = clip.getItemAt(0);
            if (item == null) return null;
            CharSequence text = item.getText();
            if (text == null || text.length() == 0) {
                text = item.coerceToText(this);
            }
            if (text == null) return null;
            String out = text.toString();
            return out.isEmpty() ? null : out;
        } catch (Throwable t) {
            return null;
        }
    }

    private void recordClip(String s) {
        if (s == null) return;
        String t = s.trim();
        if (t.isEmpty()) return;
        if (!clipHistory.isEmpty() && clipHistory.get(0).equals(t)) return;
        clipHistory.remove(t);
        clipHistory.add(0, t);
        while (clipHistory.size() > 30) clipHistory.remove(clipHistory.size() - 1);
        persistClipHistory();
    }

    private void addClipToHistory(String s) {
        if (s == null) return;
        String t = s.trim();
        if (t.isEmpty()) return;
        boolean changed = clipHistory.isEmpty() || !clipHistory.get(0).equals(t);
        recordClip(t);
        if (changed && clipboardPanel != null && clipboardPanel.getVisibility() == View.VISIBLE) {
            refreshClipboardPanel();
        }
    }

    private void persistClipHistory() {
        try {
            JSONArray arr = new JSONArray();
            for (String c : clipHistory) arr.put(c);
            prefs.edit().putString("clip_history", arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private void loadClipHistory() {
        clipHistory.clear();
        try {
            String raw = prefs.getString("clip_history", null);
            if (raw != null) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length() && clipHistory.size() < 30; i++) {
                    String t = arr.optString(i, null);
                    if (t != null && !t.trim().isEmpty()) clipHistory.add(t);
                }
            }
        } catch (Throwable ignored) {}
    }

    private TextView makeTopBtn(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(16);
        tv.setTextColor(theme.suggestionText);
        tv.setGravity(android.view.Gravity.CENTER);
        tv.setPadding(dp(8), dp(8), dp(8), dp(8));
        return tv;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        theme = KeyboardTheme.from(this);
        if (root != null) root.setBackgroundColor(theme.keyboardBg);
        if (keyboardView != null) {
            keyboardView.setTheme(theme);
            keyboardView.showLetters();
        }
        showKeyboardPanel();
        composing.setLength(0);
        composingCapitalized = false;
        lastComposingOutput = "";
        justAutoCorrected = false;
        lastAutoCorrectOriginal = null;
        lastAutoCorrectReplacement = null;
        lastWasAutoPeriod = false;

        // Re-apply chin when keyboard is shown (insets/nav state may have changed).
        applyChin();
        if (root != null) androidx.core.view.ViewCompat.requestApplyInsets(root);

        // detect field capitalization
        int inputType = info != null ? info.inputType : 0;
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        boolean isPassword = (cls == InputType.TYPE_CLASS_TEXT) && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        boolean noSuggestions = (inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0;
        boolean isEmailOrUri = (cls == InputType.TYPE_CLASS_TEXT) && (
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_URI ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);

        // auto-cap preference
        autoCapitalize = prefs.getBoolean("auto_cap", true);
        autoCorrectEnabled = prefs.getBoolean("autocorrect", true) && !isPassword && !isEmailOrUri;

        // initial shift state based on field
        capsLock = false;
        shiftArmed = shouldAutoCapAtCursor();
        if (isPassword || isEmailOrUri) shiftArmed = false;
        applyShiftToKeyboard();
        updateModeIndicator();
    }

    @Override
    public void onFinishInput() {
        super.onFinishInput();
        commitComposingText();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        // Ignore selection changes triggered by our own input (they can arrive async).
        if (ownEdit || (SystemClock.uptimeMillis() - lastEditTime) < 250) return;
        // if cursor moved by user/app, commit composing to avoid broken state
        if (composing.length() > 0) {
            commitComposingText();
        }
        // update shift state when cursor moved
        if (autoCapitalize && !capsLock) {
            boolean should = shouldAutoCapAtCursor();
            if (should != shiftArmed) {
                shiftArmed = should;
                applyShiftToKeyboard();
            }
        }
        justAutoCorrected = false;
    }

    private void applyShiftToKeyboard() {
        if (keyboardView != null) keyboardView.setShiftState(shiftArmed || capsLock, capsLock);
    }

    private boolean shouldAutoCapAtCursor() {
        if (!prefs.getBoolean("auto_cap", true)) return false;
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ei == null) return false;
        int inputType = ei.inputType;
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        if (cls != InputType.TYPE_CLASS_TEXT) return false;
        int caps = inputType & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        int capsChars = inputType & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS;
        int capsWords = inputType & InputType.TYPE_TEXT_FLAG_CAP_WORDS;
        // If field explicitly requests caps characters/words/sentences, respect. If none specified, default to sentence cap.
        boolean wantsSentence = caps != 0;
        boolean wantsWord = capsWords != 0;
        boolean wantsChar = capsChars != 0;
        if (wantsChar) return true;
        if (!wantsSentence && !wantsWord) {
            // Many apps don't set flags; default to sentence-like behavior
            wantsSentence = true;
        }

        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return wantsSentence || wantsWord;
        CharSequence before = ic.getTextBeforeCursor(100, 0);
        if (before == null) return true;
        if (before.length() == 0) return true;

        // look back past spaces
        int i = before.length() - 1;
        while (i >= 0 && Character.isWhitespace(before.charAt(i)) && before.charAt(i) != '\n') i--;
        if (i < 0) return true;
        char c = before.charAt(i);
        if (wantsSentence && (c == '.' || c == '!' || c == '?' || c == '\n')) return true;
        if (wantsWord && Character.isWhitespace(before.charAt(before.length() - 1))) return true;
        return false;
    }

    // ---------------- Listener (key events from KeyboardView) ----------------

    @Override
    public void onKey(String key) {
        if (key == null || key.isEmpty()) return;
        justAutoCorrected = false;
        lastWasAutoPeriod = false;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;

        // handle punctuation commit behavior
        if (isWordSeparator(key)) {
            handleSeparator(ic, key);
            return;
        }

        if (vietnameseMode && isLetterKey(key)) {
            handleVietnameseLetter(ic, key);
        } else {
            // direct commit (english mode or non-letter)
            commitComposingText(ic);
            sendText(ic, applyShiftToChar(key));
            maybeAutoUnshift();
        }
    }

    private boolean isLetterKey(String k) {
        if (k.length() != 1) return false;
        char c = k.charAt(0);
        return Character.isLetter(c);
    }

    private boolean isWordSeparator(String k) {
        if (k.length() != 1) return false;
        char c = k.charAt(0);
        return !Character.isLetter(c) && !Character.isDigit(c) && c != '\'' && c != '-';
    }

    private void handleVietnameseLetter(InputConnection ic, String key) {
        char c = key.charAt(0);
        // Append lowercase for engine; engine will handle case based on shift state.
        if (composing.length() == 0) {
            composingCapitalized = shiftArmed || capsLock;
            lastComposingOutput = "";
        }
        composing.append(Character.toLowerCase(c));
        boolean cap = composingCapitalized || capsLock;
        String composed = TelexEngine.transform(composing.toString(), cap);
        setComposing(ic, composed);
        maybeAutoUnshift();
    }

    private void handleSeparator(InputConnection ic, String sep) {
        // commit composing, apply autocorrect, then add separator
        String committedWord = getCurrentComposed();
        commitComposingInternal(ic, true);

        // auto-space before punctuation in some cases? No, just type punctuation.
        sendText(ic, sep);

        // Auto-capitalize after sentence-ending punctuation + space is handled on space
        if (".".equals(sep) || "!".equals(sep) || "?".equals(sep)) {
            if (autoCapitalize) {
                shiftArmed = true;
                capsLock = false;
                applyShiftToKeyboard();
            }
        }
    }

    @Override
    public void onBackspace() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ownEdit(() -> {
            if (composing.length() > 0) {
                final boolean underlineLess = prefs.getBoolean("underline_compose", false);
                composing.deleteCharAt(composing.length() - 1);
                if (composing.length() == 0) {
                    if (!underlineLess) {
                        ic.setComposingText("", 1);
                        ic.finishComposingText();
                    } else {
                        if (lastComposingOutput != null && !lastComposingOutput.isEmpty()) {
                            ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                        }
                        lastComposingOutput = "";
                    }
                    composingCapitalized = false;
                } else {
                    boolean cap = composingCapitalized || capsLock;
                    String composed = TelexEngine.transform(composing.toString(), cap);
                    if (!underlineLess) {
                        ic.setComposingText(composed, 1);
                    } else {
                        if (lastComposingOutput != null && !lastComposingOutput.isEmpty()) {
                            ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                        }
                        ic.commitText(composed, 1);
                        lastComposingOutput = composed;
                    }
                }
            } else if (justAutoCorrected && lastAutoCorrectOriginal != null && lastAutoCorrectReplacement != null) {
                // undo autocorrect: replace replacement+space with original
                CharSequence before = ic.getTextBeforeCursor(lastAutoCorrectReplacement.length() + 8, 0);
                if (before != null) {
                    String b = before.toString();
                    String needle = lastAutoCorrectReplacement + " ";
                    String needle2 = lastAutoCorrectReplacement;
                    if (b.endsWith(needle)) {
                        ic.deleteSurroundingText(needle.length(), 0);
                        ic.commitText(lastAutoCorrectOriginal, 1);
                        justAutoCorrected = false;
                        lastAutoCorrectOriginal = null;
                        lastAutoCorrectReplacement = null;
                        return;
                    } else if (b.endsWith(needle2)) {
                        ic.deleteSurroundingText(needle2.length(), 0);
                        ic.commitText(lastAutoCorrectOriginal, 1);
                        justAutoCorrected = false;
                        lastAutoCorrectOriginal = null;
                        lastAutoCorrectReplacement = null;
                        return;
                    }
                }
                justAutoCorrected = false;
                ic.deleteSurroundingText(1, 0);
            } else {
                // If there's a selection, delete it; else delete one char (safely)
                CharSequence selected = ic.getSelectedText(0);
                if (selected != null && selected.length() > 0) {
                    ic.commitText("", 1);
                } else {
                    ic.deleteSurroundingText(1, 0);
                }
            }
        });
        // After backspace, re-evaluate auto-cap
        postReevalCap();
        justAutoCorrected = false; // consume undo chance except the path above handled
    }

    @Override
    public void onDeleteWord() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ownEdit(() -> {
            if (composing.length() > 0) {
                final boolean underlineLess = prefs.getBoolean("underline_compose", false);
                if (!underlineLess) {
                    ic.setComposingText("", 1);
                    ic.finishComposingText();
                } else {
                    if (lastComposingOutput != null && !lastComposingOutput.isEmpty()) {
                        ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                    }
                }
                composing.setLength(0);
                composingCapitalized = false;
                lastComposingOutput = "";
                return;
            }
            CharSequence before = ic.getTextBeforeCursor(60, 0);
            if (before == null || before.length() == 0) return;
            int len = before.length();
            int i = len;
            // skip trailing spaces
            while (i > 0 && Character.isWhitespace(before.charAt(i - 1))) i--;
            // delete word chars
            while (i > 0 && !Character.isWhitespace(before.charAt(i - 1))) i--;
            int del = len - i;
            if (del <= 0) del = 1;
            ic.deleteSurroundingText(del, 0);
        });
        postReevalCap();
        justAutoCorrected = false;
    }

    @Override
    public void onEnter() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        ownEdit(() -> {
            commitComposingInternal(ic, true);
            sendKey(ic, KeyEvent.KEYCODE_ENTER);
        });
        if (autoCapitalize) { shiftArmed = true; capsLock = false; applyShiftToKeyboard(); }
        justAutoCorrected = false;
        lastWasAutoPeriod = false;
    }

    @Override
    public void onSpace() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        boolean doubleSpace = (now - lastSpaceTime) < 300 && !lastWasAutoPeriod && composing.length() == 0;
        lastSpaceTime = now;

        ownEdit(() -> {
            if (doubleSpace) {
                // double-space-to-period: replace last space with ". "
                CharSequence before = ic.getTextBeforeCursor(2, 0);
                if (before != null && before.length() >= 1 && before.charAt(before.length() - 1) == ' ') {
                    ic.deleteSurroundingText(1, 0);
                    ic.commitText(". ", 1);
                    lastWasAutoPeriod = true;
                    if (autoCapitalize) { shiftArmed = true; capsLock = false; applyShiftToKeyboard(); }
                    return;
                }
            }

            commitComposingInternal(ic, true);
            ic.commitText(" ", 1);
            lastWasAutoPeriod = false;
        });

        // after space, maybe arm shift
        if (autoCapitalize && shouldAutoCapAtCursor()) {
            shiftArmed = true;
            capsLock = false;
            applyShiftToKeyboard();
        }
        // justAutoCorrected remains true if we just corrected (for undo) — space sets it in commit
    }

    @Override
    public void onShift() {
        // KeyboardView already toggled its internal state; sync
        if (keyboardView != null) {
            capsLock = keyboardView.isCapsLock();
            shiftArmed = keyboardView.isShiftOn();
        }
        // If we have composing text, re-render with new case.
        // Important: do NOT use transient shiftArmed here, or auto-unshift after
        // the first letter will lowercase the whole composing word.
        InputConnection ic = getCurrentInputConnection();
        if (ic != null && composing.length() > 0) {
            if (capsLock) composingCapitalized = true;
            final boolean cap = composingCapitalized || capsLock;
            final boolean underlineLess = prefs.getBoolean("underline_compose", false);
            final String composed = TelexEngine.transform(composing.toString(), cap);
            ownEdit(() -> {
                ic.beginBatchEdit();
                try {
                    if (!underlineLess) {
                        ic.setComposingText(composed, 1);
                    } else {
                        if (lastComposingOutput != null && !lastComposingOutput.isEmpty()) {
                            ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                        }
                        ic.commitText(composed, 1);
                    }
                } finally {
                    ic.endBatchEdit();
                }
            });
            lastComposingOutput = composed;
        }
    }

    @Override
    public void onSymbols() {
        // commit composing when switching layout
        commitComposingText();
    }

    @Override
    public void onSwitchLang() {
        commitComposingText();
        vietnameseMode = !vietnameseMode;
        prefs.edit().putBoolean("vi_mode", vietnameseMode).apply();
        updateModeIndicator();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        boolean panelOpen = (emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE)
                || (clipboardPanel != null && clipboardPanel.getVisibility() == View.VISIBLE);
        if (keyCode == KeyEvent.KEYCODE_BACK && panelOpen) {
            showKeyboardPanel();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onEmoji() {
        showEmojiPanel();
    }

    @Override
    public void onClipboard() {
        showClipboardPanel();
    }

    @Override
    public void onMoveCursor(int deltaChars) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || deltaChars == 0) return;
        commitComposingText(ic);
        ownEdit(() -> {
            CharSequence before = ic.getTextBeforeCursor(1000, 0);
            CharSequence after = ic.getTextAfterCursor(1000, 0);
            int beforeLen = before == null ? 0 : before.length();
            int afterLen = after == null ? 0 : after.length();
            // We can't read absolute cursor reliably; use relative move via setSelection hack
            // Use InputConnection.commitText no. Best: send DPAD.
            // But we need relative moves: deltaChars > 0 means move right
            // We'll use extracted selection if possible, else key events.
            // Simpler: use ic.setSelection by getting current cursor from ExtractedText
            android.view.inputmethod.ExtractedText et = ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
            if (et != null) {
                int selStart = et.selectionStart;
                int selEnd = et.selectionEnd;
                int newPos = selEnd + deltaChars;
                if (newPos < 0) newPos = 0;
                int textLen = et.text != null ? et.text.length() : 0;
                if (newPos > textLen) newPos = textLen;
                ic.setSelection(newPos, newPos);
            } else {
                // fallback: key events
                int steps = Math.abs(deltaChars);
                int key = deltaChars > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                for (int i = 0; i < steps; i++) sendKey(ic, key);
            }
        });
    }

    @Override
    public void onLongPressKey(String key, View anchor) {
        // show accent popup (for long-press accents). when picked, commit as char (bypass telex)
        if (keyboardView == null) return;
        keyboardView.showAccentPopup(anchor, key, picked -> {
            InputConnection ic = getCurrentInputConnection();
            if (ic == null) return;
            ownEdit(() -> {
                // If composing, commit it first then insert picked accent char
                commitComposingInternal(ic, true);
                ic.commitText(picked, 1);
            });
            justAutoCorrected = false;
            maybeAutoUnshift();
            postReevalCap();
        });
    }

    // ---------------- Core helpers ----------------

    private void setComposing(InputConnection ic, String text) {
        final boolean underlineLess = prefs.getBoolean("underline_compose", false);
        ownEdit(() -> {
            ic.beginBatchEdit();
            try {
                if (!underlineLess) {
                    ic.setComposingText(text, 1);
                } else {
                    // Lotus-style: no underline/preedit span. Replace our last output directly.
                    // We track lastCommittedComposing to know how much to replace.
                    if (lastComposingOutput != null && !lastComposingOutput.isEmpty()) {
                        ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                    }
                    ic.commitText(text, 1);
                }
            } finally {
                ic.endBatchEdit();
            }
        });
        lastComposingOutput = text;
    }

    private void sendText(InputConnection ic, String text) {
        ownEdit(() -> ic.commitText(text, 1));
    }

    private void sendKey(InputConnection ic, int keyCode) {
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
    }

    private String getCurrentComposed() {
        if (composing.length() == 0) return "";
        boolean cap = composingCapitalized || capsLock;
        return TelexEngine.transform(composing.toString(), cap);
    }

    private void commitComposingText() {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) commitComposingInternal(ic, false);
    }

    private void commitComposingText(InputConnection ic) {
        commitComposingInternal(ic, false);
    }

    private void commitComposingInternal(InputConnection ic, boolean doAutoCorrect) {
        if (composing.length() == 0) {
            composingCapitalized = false;
            lastComposingOutput = "";
            return;
        }
        String composed = getCurrentComposed();
        String originalRaw = composing.toString();
        String toCommit = composed;

        if (doAutoCorrect && autoCorrectEnabled) {
            String corrected = AutoCorrect.correct(composed, vietnameseMode);
            if (corrected == null && !vietnameseMode) {
                corrected = AutoCorrect.correct(originalRaw, false);
            }
            if (corrected != null && !corrected.equals(composed)) {
                lastAutoCorrectOriginal = composed;
                lastAutoCorrectReplacement = corrected;
                justAutoCorrected = true;
                toCommit = corrected;
            } else {
                justAutoCorrected = false;
            }
        } else {
            if (!doAutoCorrect) justAutoCorrected = false;
        }

        final String finalText = toCommit;
        final boolean underlineLess = prefs.getBoolean("underline_compose", false);
        ownEdit(() -> {
            ic.beginBatchEdit();
            try {
                if (!underlineLess) {
                    ic.setComposingText(finalText, 1);
                    ic.finishComposingText();
                } else {
                    // Text is already committed in underline-less mode; only replace if autocorrect changed it.
                    if (lastComposingOutput != null && !lastComposingOutput.equals(finalText)) {
                        ic.deleteSurroundingText(lastComposingOutput.length(), 0);
                        ic.commitText(finalText, 1);
                    }
                }
            } finally {
                ic.endBatchEdit();
            }
        });
        composing.setLength(0);
        composingCapitalized = false;
        lastComposingOutput = "";
    }

    private void ownEdit(Runnable r) {
        ownEdit = true;
        lastEditTime = SystemClock.uptimeMillis();
        try {
            r.run();
        } finally {
            // Mark time so async selection updates caused by our own edit are ignored.
            lastEditTime = SystemClock.uptimeMillis();
            ownEdit = false;
        }
    }

    private void maybeAutoUnshift() {
        if (shiftArmed && !capsLock) {
            shiftArmed = false;
            applyShiftToKeyboard();
        }
    }

    private void postReevalCap() {
        // synchronous re-eval keeps shift/caps state feeling immediate
        if (autoCapitalize && !capsLock && composing.length() == 0) {
            boolean should = shouldAutoCapAtCursor();
            if (should != shiftArmed) {
                shiftArmed = should;
                applyShiftToKeyboard();
            }
        }
    }

    private void toggleLanguage() {
        commitComposingText();
        vietnameseMode = !vietnameseMode;
        prefs.edit().putBoolean("vi_mode", vietnameseMode).apply();
        updateModeIndicator();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        // keep internal mode; subtype switch not required
    }

    private void updateModeIndicator() {
        if (modeIndicator != null) {
            modeIndicator.setText(vietnameseMode ? "VI" : "EN");
            modeIndicator.setTextColor(theme.suggestionAccent);
        }
    }

    private void pasteFromClipboard() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        String t = readPrimaryClip();
        if (t == null || t.isEmpty()) return;
        commitComposingText(ic);
        final String text = t;
        ownEdit(() -> ic.commitText(text, 1));
        justAutoCorrected = false;
        recordClip(text);
    }

    private void openSettings() {
        try {
            android.content.Intent intent = new android.content.Intent(this, MainActivity.class);
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception ignored) {}
    }

    private void insertText(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        commitComposingText(ic);
        ownEdit(() -> ic.commitText(s, 1));
    }

    private String applyShiftToChar(String key) {
        if (key.length() == 1 && Character.isLetter(key.charAt(0))) {
            if (shiftArmed || capsLock) return key.toUpperCase(Locale.ROOT);
        }
        return key;
    }

    private void applyChin() {
        if (root == null) return;
        int pref = dp(prefs.getInt("chin_dp", 12));
        boolean addNav = prefs.getBoolean("chin_add_nav_inset", false);
        int chin = pref + (addNav ? lastNavBottom : 0);
        if (chin < 0) chin = 0;
        root.setPadding(0, 0, 0, chin);
        root.requestLayout();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (prefs != null && prefListener != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        if (clipboardManager != null && clipListener != null) {
            try { clipboardManager.removePrimaryClipChangedListener(clipListener); } catch (Throwable ignored) {}
        }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
