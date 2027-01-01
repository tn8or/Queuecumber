#!/usr/bin/env bash
# PROBE, reverted before review: an app that really hangs, under FoldTest.
set -u
adb root; sleep 5; adb wait-for-device
adb logcat -G 16M
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
hang() {
  adb shell am start -W -a android.settings.SETTINGS
  sleep 5
  pid=$(adb shell pidof com.android.settings | tr -d '\r' | cut -d' ' -f1)
  echo "settings pid: $pid"
  adb shell kill -STOP "$pid"
  for _ in 1 2 3; do adb shell input tap 300 500; sleep 1; done
  sleep 20
  adb logcat -d | grep 'ANR in' | tail -3
  adb shell dumpsys window windows | grep -iE 'Window #.*(not responding|Application)' | head
}
run() {
  echo "PROBE keepDialogs=$1"
  adb shell am instrument -w -e keepDialogs "$1" \
    -e class dk.queuecumber.app.ui.FoldTest#aVideoPlaysOnThroughFolding \
    dk.queuecumber.app.test/androidx.test.runner.AndroidJUnitRunner | tee "/tmp/probe$1"
}
hang
run 1
run 0
adb shell kill -CONT "$pid"
adb logcat -d -v raw -s UITREE:I
grep -q 'beside the scrubber: ff666666' /tmp/probe1 && grep -q 'OK (1 test)' /tmp/probe0 && echo "PROBE PROVEN"
