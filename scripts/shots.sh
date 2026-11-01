#!/usr/bin/env bash
# Takes real screenshots of the debug app on an emulator (CI only). Output: shots/*.png
set -eu
APK=app/build/outputs/apk/debug/app-debug.apk
PKG=app.aks.journal
mkdir -p shots
adb install -r -g "$APK"
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
# Slow CI emulators show "System UI isn't responding"; hide such dialogs and let the system settle.
adb shell settings put global hide_error_dialogs 1 || true
sleep 45
demo() { adb shell am start -W -n "$PKG/.MainActivity" -a "$PKG.DEMO" "$@" >/dev/null; sleep 3; }
shoot() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true; sleep 1; adb exec-out screencap -p > "shots/$1.png"; echo "shot $1"; }
demo --ez seed true --es route today
sleep 4
for mode in light dark; do
  if [ "$mode" = dark ]; then adb shell cmd uimode night yes; else adb shell cmd uimode night no; fi
  sleep 3
  demo --es route tour;     shoot "$mode-0-tour"
  demo --es route today;    shoot "$mode-1-today"
  demo --es route journal;  shoot "$mode-2-journal"
  demo --es route ask;      shoot "$mode-3-ask"
  demo --es route entry:demo-board-0001; shoot "$mode-4-entry"
  demo --es route entry:demo-walk-0002;  shoot "$mode-5-voice-note"
  demo --es route write;    shoot "$mode-6-write"
  demo --es route settings; shoot "$mode-7-settings"
  demo --es route storage;  shoot "$mode-8-storage"
done
