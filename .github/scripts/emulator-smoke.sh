#!/usr/bin/env bash
# Installs the R8-shrunk release APK on the CI emulator, opens every page and screenshots it,
# and fails if the app crashes. LSPosed is not installed there, so the app shows the inactive
# module state, and exporting fails for lack of root: both are expected.
set -euo pipefail
APK=$1
OUT=${2:-emulator-shots}
PKG=io.github.artifical0.fcmfix.coloros
HERE=$(dirname "$0")
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

on_exit() {
  if [ "$?" -ne 0 ]; then
    adb logcat -d -b crash > "$OUT/crash.txt" || true
    adb shell dumpsys activity activities > "$OUT/activities.txt" || true
    shot failure || true
  fi
}
trap on_exit EXIT

# Taps the node whose text or content-desc is $1, scrolling down when a lazy list has not
# composed it yet.
tap() {
  local point attempt snapshot
  # UI labels may contain slashes (e.g. "语言 / Language"); never use them as paths.
  snapshot="$OUT/ui-latest.xml"
  for attempt in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null
    adb pull /sdcard/ui.xml "$snapshot" > /dev/null
    if point=$(python3 "$HERE/ui_tap.py" "$snapshot" "$1" 2> /dev/null); then
      adb shell input tap $point
      sleep 2
      return
    fi
    swipe_up
  done
  echo "::error::not on screen: $1"
  exit 1
}

swipe_up() {
  local size w h
  size=$(adb shell wm size | sed -n 's/.*: \([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)
  read -r w h <<< "$size"
  adb shell input swipe $((w / 2)) $((h * 7 / 10)) $((w / 2)) $((h * 3 / 10)) 300
  sleep 1
}

check() {
  if ! adb shell pidof "$PKG" > /dev/null; then
    echo "::error::FCMFix is not running after: $1"
    adb logcat -d -b crash
    exit 1
  fi
}

wait_for_app() {
  local attempt focus
  for attempt in {1..10}; do
    focus=$(adb shell dumpsys window | grep 'mCurrentFocus=' || true)
    case "$focus" in
      *"$PKG/"*) return 0 ;;
      *GrantPermissionsActivity*) adb shell input keyevent KEYCODE_BACK ;;
    esac
    sleep 1
  done
  echo "::error::Expected FCMFix in foreground, got $focus"
  exit 1
}

adb install -r -g "$APK"
adb logcat -c
adb shell am start -W -n "$PKG/com.kooritea.fcmfix.MainActivity"
# The app list scan and the wait for LSPosed (3 s) both have to finish.
sleep 10
wait_for_app
shot 01_status; check launch

tap 'Copy results'; shot 02_copied; check copy
tap 'Export report'
tap 'Public summary (recommended)'
shot 03_public; check public
tap Close
tap 'Export report'
tap 'Full report (root)'; sleep 3; shot 03_export_failed; check export
tap OK

tap Apps; sleep 2; shot 04_apps; check apps
tap Search
adb shell input text com.android.settings
sleep 2; shot 05_search
# The search field holds the package name too; tap the result by its label.
tap Settings; sleep 2; shot 06_app_detail; check detail
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1

tap Diagnostics; shot 07_diagnostics; check diagnostics
tap Timeline; shot 07_timeline; check timeline
tap Settings; shot 08_settings; check settings
tap Language; shot 08_language; check language
tap 简体中文; sleep 3; shot 08_settings_zh; check language_zh
tap '语言 / Language'
tap English; sleep 3; shot 08_settings_en; check language_en
adb shell input keyevent KEYCODE_BACK; sleep 1
shot 09_back; check back

# Recreate the activity (as after a theme or font change) and come back.
adb shell cmd uimode night yes; sleep 3; shot 10_night; check night
adb shell cmd uimode night no; sleep 2

# Android also exposes the app locale in system settings. It must survive process death.
adb shell cmd locale set-app-locales "$PKG" --user 0 --locales zh
sleep 3
adb shell am force-stop "$PKG"
sleep 1
adb shell am start -W -n "$PKG/com.kooritea.fcmfix.MainActivity"
sleep 6
wait_for_app
tap 应用; shot 11_apps_zh; check persisted_language
adb shell cmd locale set-app-locales "$PKG" --user 0 --locales en
sleep 3
adb shell settings put system font_scale 1.5
sleep 3; shot 12_large_font; check large_font
adb shell settings put system font_scale 1.0

if adb logcat -d -b crash | grep -q "$PKG"; then
  echo "::error::FCMFix crashed"
  adb logcat -d -b crash
  exit 1
fi
adb logcat -d > "$OUT/logcat.txt"
echo "smoke test passed"
