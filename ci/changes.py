# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Says whether a change needs the Apple CI jobs (ci.yml).

Reads changed file paths, one per line, on stdin and prints "apple=true"
or "apple=false" (the format of $GITHUB_OUTPUT), with the reason on
stderr. With no paths at all it says true: when in doubt, test.

Only files that can't change the iPhone, iPad or Apple TV app skip the
jobs: the Android app and its workflow, the sync server and its workflow,
and the website (docs/) and its check. Everything else runs them, including shared-tests/ (test data the
Swift and the Kotlin tests both read), ci/ and any other workflow.

With --same-as-main FILE (paths, one per line, that differ from main), a
changed path that is the same as on main doesn't count: main's own run
tested it. That is for branches other than main, such as android, where
merging main in brings main's iOS changes along.
"""

import sys

# Folders (ending in /) and files that never affect the Apple apps.
NOT_APPLE = (
    "android/",
    ".github/workflows/android.yml",
    ".github/workflows/android-screenshots.yml",
    "ci/android-heap.sh",
    "ci/android-screenshots.sh",
    "ci/android-test-dump.sh",
    "sync-server/",
    ".github/workflows/sync-server.yml",
    "docs/",
    ".github/workflows/pages-check.yml",
    "README.md",
)


def affects_apple(path: str) -> bool:
    return not any(
        path.startswith(p) if p.endswith("/") else path == p for p in NOT_APPLE
    )


def main() -> None:
    paths = [line.strip() for line in sys.stdin if line.strip()]
    apple = [p for p in paths if affects_apple(p)]
    if len(sys.argv) == 3 and sys.argv[1] == "--same-as-main":
        with open(sys.argv[2]) as f:
            differs = {line.strip() for line in f if line.strip()}
        as_on_main = [p for p in apple if p not in differs]
        if as_on_main:
            print(f"Already tested on main: {len(as_on_main)} file(s).", file=sys.stderr)
        apple = [p for p in apple if p in differs]
    if not paths:
        print("No changed files found: running everything.", file=sys.stderr)
        result = True
    elif apple:
        shown = ", ".join(apple[:10]) + (" ..." if len(apple) > 10 else "")
        print(f"Apple jobs needed for: {shown}", file=sys.stderr)
        result = True
    else:
        print(
            f"All {len(paths)} changed files are Android, sync server or website only, "
            "or as on main: skipping the Apple jobs.",
            file=sys.stderr,
        )
        result = False
    print(f"apple={'true' if result else 'false'}")


if __name__ == "__main__":
    main()
