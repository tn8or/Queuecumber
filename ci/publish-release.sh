#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# Publishes the GitHub release for an uploaded build: creates tag $TAG at
# $SHA, named "Queuecumber $VERSION", with $NOTES, the build number and the
# pull requests merged between $BASE and $SHA (Renovate's left out, and the
# Android app's: those merged into the android branch, and ones that change
# only Android files).
#
# Used by the TestFlight workflow after the uploads, and by the GitHub
# release workflow to publish one by hand for a build already uploaded.
#
# Needs GH_TOKEN (contents: write), GITHUB_REPOSITORY, VERSION, SHA, BASE
# (the previous version's tag, or a commit), BUILD_NUMBER and PLATFORM
# (iPhone, Apple TV or both). Optional: NOTES.
#
# The notes come from the merge commits, not from GitHub's generated notes,
# so the previous version needs no tag: 1.0 predates the tags, and the
# workflow token can't tag an older commit whose workflow files differ from
# main's (that needs the workflows permission, which it never has).

set -euo pipefail

: "${GH_TOKEN:?}" "${GITHUB_REPOSITORY:?}" "${VERSION:?}" "${SHA:?}" "${BASE:?}" "${BUILD_NUMBER:?}" "${PLATFORM:?}"
TAG="v$VERSION"
REPO="repos/$GITHUB_REPOSITORY"

# Already published (a re-run): nothing to do.
if URL=$(gh api "$REPO/releases/tags/$TAG" --jq .html_url 2>/dev/null); then
  echo "$TAG is already released: $URL"
  echo "### [$TAG]($URL) was already released" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
  exit 0
fi

# The pull requests merged since $BASE, oldest first, from the merge commits.
# A failed call stops the script (inherit_errexit), rather than publishing
# a release with no changes listed.
shopt -s inherit_errexit
PRS=""
page=1
while :; do
  json=$(gh api "$REPO/compare/$BASE...$SHA?per_page=100&page=$page")
  [ "$(jq '.commits | length' <<<"$json")" -eq 0 ] && break
  PRS+=$(jq -r '.commits[].commit.message | select(startswith("Merge pull request #"))
                | split("\n")[0] | capture("^Merge pull request #(?<n>[0-9]+) from (?<b>\\S+)")
                | select(.b | test("/renovate/") | not) | .n' <<<"$json")$'\n'
  page=$((page + 1))
  [ "$page" -gt 10 ] && break
done
# Is pull request $1 about the Android app alone? Merged into the android
# branch, the android branch itself, or every file it changes Android's.
android_only() {
  local info base head files page_files page=1
  # Plain assignments with || exit: this function runs in an && list, where
  # set -e is off, and a failed call must not drop a pull request.
  info=$(gh api "$REPO/pulls/$1" --jq '"\(.base.ref) \(.head.ref)"') || exit 1
  read -r base head <<<"$info"
  [ "$base" = android ] || [ "$head" = android ] && return 0
  files=""
  while :; do
    page_files=$(gh api "$REPO/pulls/$1/files?per_page=100&page=$page" --jq '.[].filename') || exit 1
    [ -n "$page_files" ] || break
    files+="$page_files"$'\n'
    page=$((page + 1))
    [ "$page" -gt 30 ] && break # GitHub lists at most 3,000 files.
  done
  [ -n "$files" ] && ! grep -v -E '^(android/|\.github/workflows/android[^/]*\.yml$|ci/android-)' <<<"${files%$'\n'}" > /dev/null
}
CHANGES=""
for n in $PRS; do
  android_only "$n" && continue
  title=$(gh api "$REPO/pulls/$n" --jq .title)
  CHANGES+="* $title (#$n)"$'\n'
done
[ -n "$CHANGES" ] || CHANGES="* No merged pull requests since the last version."$'\n'

case "$PLATFORM" in
  both) APPS="iPhone, iPad and Apple TV" ;;
  "Apple TV") APPS="Apple TV" ;;
  *) APPS="iPhone and iPad" ;;
esac

BODY=$(
  if [ -n "${NOTES:-}" ]; then printf '%s\n\n' "$NOTES"; fi
  printf 'Build %s for %s, uploaded to TestFlight. On the App Store once Apple has approved it.\n\n' "$BUILD_NUMBER" "$APPS"
  printf "## What's changed\n\n%s\n" "$CHANGES"
  printf '**Full changes**: https://github.com/%s/compare/%s...%s\n' "$GITHUB_REPOSITORY" "${BASE::12}" "$TAG"
)

if [ "${DRY_RUN:-}" = 1 ]; then
  printf 'Would release %s at %s:\n\n%s\n' "$TAG" "${SHA::7}" "$BODY"
  exit 0
fi

URL=$(gh api "$REPO/releases" -f tag_name="$TAG" -f target_commitish="$SHA" \
  -f name="Queuecumber $VERSION" -f body="$BODY" --jq .html_url)
echo "Released $TAG: $URL"
echo "### Released [$TAG]($URL)" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
