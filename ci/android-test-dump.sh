#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.
#
# After a failed or hung instrumented test run (android.yml): what the
# emulator can still tell. The last tests the runner started, the app's
# crashes and the system's last words, the Compose tree and screenshot of a
# failed test (FailureReport), and, if the app is still running (a hung
# test), the stacks of its main and test threads.
set -u
echo "::group::Last tests started"
adb logcat -d -s TestRunner:I | grep -E 'started|finished|failed' | tail -20
echo "::endgroup::"
pid=$(adb shell pidof dk.queuecumber.app | tr -d '\r')
if [ -n "$pid" ]; then
  echo "::group::Thread stacks of the running app (pid $pid)"
  adb root > /dev/null 2>&1 && sleep 3
  adb shell kill -3 "$pid"
  sleep 5
  trace=$(adb shell 'ls -t /data/anr 2>/dev/null | head -1' | tr -d '\r')
  if [ -n "$trace" ]; then
    adb shell cat "/data/anr/$trace" | awk '/^"(main|Instr: )/{p=1} p&&/^$/{p=0} p' | head -200
  else
    adb logcat -d | grep -A40 -E '"(main|Instr: )' | head -200
  fi
  echo "::endgroup::"
fi
adb logcat -d -b crash | tail -200
adb logcat -d | grep -E -A25 'FATAL EXCEPTION|ANR in|Fatal signal' | tail -300
adb logcat -d -v raw -s UITREE:I
exit 1
