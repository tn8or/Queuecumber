#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# Waits until the CI workflow has finished for one commit, then passes if
# CI passed and fails if it did not. Used by the hand-started workflows
# (Screenshots, TestFlight), so they can be started while CI is still
# running and then build exactly the commit CI tested.
#
# Needs GH_TOKEN (with actions: read), GITHUB_REPOSITORY and SHA.
# Optional: CI_WORKFLOW (default ci.yml), POLL_SECONDS (default 30),
# APPEAR_MINUTES: how long to wait for a CI run to show up at all
# (default 10; right after a merge the push run can take a moment).

set -euo pipefail

: "${GH_TOKEN:?}" "${GITHUB_REPOSITORY:?}" "${SHA:?}"
WORKFLOW="${CI_WORKFLOW:-ci.yml}"
POLL="${POLL_SECONDS:-30}"
APPEAR_MINUTES="${APPEAR_MINUTES:-10}"

started=$(date +%s)
last=""
while true; do
  # Newest run for this commit first. A re-run keeps its run id, so its
  # status and conclusion are always the latest attempt's.
  read -r count status conclusion url < <(
    gh api "repos/$GITHUB_REPOSITORY/actions/workflows/$WORKFLOW/runs?head_sha=$SHA&per_page=20" \
      --jq '[.workflow_runs[]] | sort_by(.created_at) | reverse
            | "\(length) \(.[0].status // "-") \(.[0].conclusion // "-") \(.[0].html_url // "-")"'
  ) || { echo "GitHub API call failed, trying again in ${POLL}s"; sleep "$POLL"; continue; }

  if [ "$count" = 0 ]; then
    if [ $(( $(date +%s) - started )) -ge $(( APPEAR_MINUTES * 60 )) ]; then
      echo "::error::No $WORKFLOW run for ${SHA:0:7} after $APPEAR_MINUTES minutes. Run CI for this commit, then start this workflow again."
      exit 1
    fi
    [ "$last" = none ] || echo "No $WORKFLOW run for ${SHA:0:7} yet, waiting."
    last=none
  elif [ "$status" != completed ]; then
    [ "$last" = "$status" ] || echo "CI for ${SHA:0:7} is $status, waiting: $url"
    last=$status
  else
    case "$conclusion" in
      success)
        echo "CI passed for ${SHA:0:7}: $url"
        exit 0 ;;
      cancelled)
        echo "::error::CI for ${SHA:0:7} was cancelled (often because a newer commit reached main), so this commit was never fully tested: $url Start this workflow again on the newer commit."
        exit 1 ;;
      *)
        echo "::error::CI for ${SHA:0:7} ended '$conclusion', so nothing is built from it: $url"
        exit 1 ;;
    esac
  fi
  sleep "$POLL"
done
