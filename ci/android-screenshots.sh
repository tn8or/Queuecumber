#!/bin/sh
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Takes the Google Play screenshots on the running emulator:
#   ci/android-screenshots.sh DEVICE LANGUAGE OUT_DIR   (run from android/)
# Installs the debug app and its tests (built already), sets the clock and
# status bar Google's own screenshots use, runs ScreenshotTest and copies
# what it saved to OUT_DIR as DEVICE-android-LANGUAGE-NN-screen.png.
set -eu
device=$1 language=$2 out=$3
app=dk.queuecumber.app

adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd uimode night no
# Demo mode: 9:41 (09.41 in Danish), full signal and battery, no notifications.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
demo enter
demo clock -e hhmm 0941
demo network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4
demo battery -e level 100 -e plugged false
demo notifications -e visible false

adb shell am instrument -w -r -e class "$app.store.ScreenshotTest" \
  -e screenshots 1 -e language "$language" "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee instrument.log
# am instrument exits 0 even when a test fails.
if grep -q -E "FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed" instrument.log; then exit 1; fi

mkdir -p "$out"
for name in $(adb shell run-as "$app" ls files/screenshots | tr -d '\r'); do
  adb exec-out run-as "$app" cat "files/screenshots/$name" > "$out/$device-android-$language-$name"
done
demo exit
ls -l "$out"
[ -n "$(ls "$out")" ]
