#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# Gives the emulator's Android 10 a larger Java heap before the tests
# (android.yml). The emulator is started with heap-size, but system_server
# has still run with Android's 16 MB default and crashed out of memory
# mid-run, taking the tests with it. So set the size here and restart
# Android's Java side, which reads it only as it starts. Later versions
# haven't had the problem and are left alone.
set -eu
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 29 ] || exit 0
echo "Heap before: '$(adb shell getprop dalvik.vm.heapsize | tr -d '\r')'"
adb root
adb wait-for-device
adb shell setprop dalvik.vm.heapsize 512m
adb shell stop
adb shell setprop sys.boot_completed 0
adb shell start
for _ in $(seq 60); do
  if [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; then
    echo "Heap now: '$(adb shell getprop dalvik.vm.heapsize | tr -d '\r')'"
    adb shell input keyevent 82 # Past the lock screen.
    exit 0
  fi
  sleep 2
done
echo "Android didn't come back after the restart." >&2
exit 1
