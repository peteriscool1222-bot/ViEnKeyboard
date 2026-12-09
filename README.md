# ViEnKeyboard

A lightweight Android IME (keyboard) for **Vietnamese (Telex) + English**, rebuilt as a clean Gradle/Java project.

This repo is a clean reimplementation (not the original obfuscated/decompiled source) inspired by the original `ViEnKeyboard` app behavior, with a focus on smoother typing and practical Telex fixes.

## Features

- **Vietnamese Telex + English** typing (toggle VI/EN)
- **Two layouts**
  - **Classic**: Gboard-like staggered layout
  - **Precision**: iOS-style straight rows + dedicated number row
- **Telex engine (native Java, no NDK)** with common fixes (e.g. `dd/đ`, tone placement cases like `hoà/uý`, `ươ`/`qu`/`gi` handling)
- **Typing UX**
  - Double-space to period
  - Swipe left on backspace to delete a word
  - Swipe on spacebar to move cursor
  - Long-press for accents / key variants
  - Optional underline-less composing mode (fcitx-lotus style feel)
  - Auto-capitalize / autocorrect toggles
- **Customizable feel/layout**
  - Adjustable bottom chin height
  - Optional nav-bar inset for chin (only if needed)
  - Adjustable key row height
  - Fast performance profile toggle (snappier press/animation/haptics settings)
- **Panels**
  - Emoji picker panel
  - Clipboard panel (on-demand read + local history)

## Project

- Package: `com.example.vienkeyboard`
- IME service: `com.you.vienkeyboard.ViEnKeyboardIME`
- Min SDK: 24
- Target/Compile SDK: 34

## Build (command line)

This project was built with a portable toolchain on Linux (no Android Studio IDE required).

```bash
# Example (adjust paths to your environment)
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk17
export PATH="$JAVA_HOME/bin:/path/to/gradle/bin:$PATH"

gradle assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Install / Enable

1. Install the debug APK on your Android device.
2. Open the app (**ViEnKeyboard**) and tap:
   - **Enable keyboard**
   - **Switch to ViEnKeyboard**
3. In keyboard settings, adjust layout/typing options as needed.

## Notes

- Haptics depend on device/system vibration settings (and OEM behavior). The app includes a vibrator fallback, but system haptics may still be suppressed.
- Clipboard is intentionally read **on demand** (when opening the clipboard panel / using paste action) to avoid noisy background clipboard capture.

## Status

Personal/experimental project. Expect rough edges and report issues with:
- device + Android version
- layout mode (Classic/Precision)
- exact key sequence
- expected vs actual output
