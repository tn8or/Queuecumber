#!/bin/bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# Checks that an app links a framework weakly, so it still starts on an iOS
# version without it.
#
# Usage: check-weak-frameworks.sh APP FRAMEWORK...
set -euo pipefail

APP=$1
shift
NAME=$(basename "$APP" .app)
for FRAMEWORK in "$@"; do
  LINKS=""
  # Debug builds keep the code in a library beside the executable.
  for BINARY in "$APP/$NAME" "$APP/$NAME.debug.dylib"; do
    [ -f "$BINARY" ] || continue
    LINKS+=$(otool -l "$BINARY" | awk -v f="/$FRAMEWORK.framework/" '$1 == "cmd" { cmd = $2 } $1 == "name" && index($2, f) { print cmd }')$'\n'
  done
  LINKS=$(echo "$LINKS" | sort -u | sed '/^$/d')
  if [ "$LINKS" != LC_LOAD_WEAK_DYLIB ]; then
    echo "::error::$FRAMEWORK should be linked weakly, found: ${LINKS:-no link}" >&2
    exit 1
  fi
  echo "$FRAMEWORK is linked weakly."
done
