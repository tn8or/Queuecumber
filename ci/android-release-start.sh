#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Starts the release build on the running emulator (android.yml) and fails
# if it doesn't stay open. R8 shrinks only the release build, so the
# instrumented tests, which use the debug build, can't see what it breaks.
# Also fails if ML Kit itself is broken (Google Play build 102): the app
# catches that and carries on without Gemini Nano, so only its log tells.
# The APK is signed with the debug key here; its code is what Google Play gets.
set -euo pipefail
app=dk.queuecumber.app
cd "$(dirname "$0")/../android"
apksigner=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
apk=$(mktemp -d)/release.apk
"$apksigner" sign --ks app/debug.keystore --ks-pass pass:android --out "$apk" \
  app/build/outputs/apk/release/app-release-unsigned.apk

adb uninstall "$app" > /dev/null 2>&1 || true
adb install "$apk"
adb logcat -c
adb logcat -b crash -c

running() { adb shell pidof "$app" | tr -d '\r' || true; }
fail() {
  echo "::error::The release build $1"
  adb logcat -d -b crash | tail -200
  exit 1
}

# Twice: a first start with no library, then one that opens it again.
for start in first second; do
  adb shell am start -W -n "$app/.MainActivity"
  pid=$(running)
  [ -n "$pid" ] || fail "closed right after the $start start"
  sleep 15
  # The same process: a service can bring a crashed app's process back.
  [ "$(running)" = "$pid" ] || fail "closed within 15 seconds of the $start start"
  [ -z "$(adb logcat -d -b crash | grep "$app" || true)" ] || fail "crashed after the $start start"
  echo "The release build stayed open after the $start start."
  adb shell am force-stop "$app"
done

# The emulator has no Gemini Nano. ML Kit answers that with a status or an
# error code of its own; any other exception means R8 broke ML Kit.
nano=$(adb logcat -d -v raw -s Nano:I | grep '^Not used' || true)
echo "Gemini Nano: ${nano:-nothing logged}"
grep -qE '^Not used( yet)?: (status|error) ' <<< "$nano" || fail "got no answer from ML Kit about Gemini Nano"
adb uninstall "$app" > /dev/null
