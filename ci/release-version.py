# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Works out the version a Release run builds.

Reads the repository's tag names, one per line, on stdin. Versions are
tags named v1.2 or v1.2.3; other tags are ignored. With none at all, the
current version is FIRST_VERSION (1.0, the first App Store release, which
predates the tags).

Environment:
  BUMP     none, patch, minor or major
  VERSION  an exact version instead (e.g. 1.1.0); wins over BUMP. The
           current version itself makes another test build of it, which
           Apple takes only until that version is approved

Prints, in the format of $GITHUB_OUTPUT:
  version=1.0.1        what to build (CFBundleShortVersionString)
  tag=v1.0.1           the tag to create
  previous_tag=v1.0    the last released version's tag
  release=true|false   false for a test build, with no tag or GitHub
                       release. BUMP=none builds the next patch version:
                       Apple refuses builds of an approved version
  first=true|false     no version tags yet: count changes from 1.0's
                       commit, as there is no previous_tag

Fails, with the reason on stderr, on a malformed version, or one that is
lower than the current version.
"""

import os
import re
import sys

FIRST_VERSION = "1.0"
TAG = re.compile(r"^v(\d+)\.(\d+)(?:\.(\d+))?$")
VERSION = re.compile(r"^(\d+)\.(\d+)(?:\.(\d+))?$")


def key(version: str) -> tuple[int, int, int]:
    m = VERSION.match(version)
    assert m, version
    return (int(m[1]), int(m[2]), int(m[3] or 0))


def bumped(version: str, bump: str) -> str:
    major, minor, patch = key(version)
    if bump == "major":
        return f"{major + 1}.0.0"
    if bump == "minor":
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


def fail(message: str) -> None:
    print(f"::error::{message}", file=sys.stderr)
    sys.exit(1)


def main() -> None:
    bump = os.environ.get("BUMP", "none").strip()
    wanted = os.environ.get("VERSION", "").strip().removeprefix("v")
    if bump not in ("none", "patch", "minor", "major"):
        fail(f"Unknown bump {bump!r}: use none, patch, minor or major.")

    versions = [line.strip()[1:] for line in sys.stdin if TAG.match(line.strip())]
    first = not versions
    current = max(versions, key=key) if versions else FIRST_VERSION

    if wanted:
        if not VERSION.match(wanted):
            fail(f"Version {wanted!r} is not like 1.2 or 1.2.3.")
        if key(wanted) < key(current):
            fail(f"Version {wanted} is lower than the current version, {current}.")
        version, release = wanted, key(wanted) > key(current)
    elif bump == "none":
        version, release = bumped(current, "patch"), False
    else:
        version, release = bumped(current, bump), True

    print(f"Current version {current}; building {version}"
          f"{' as a release' if release else ' as a test build (no release)'}.",
          file=sys.stderr)
    print(f"version={version}")
    print(f"tag=v{version}")
    print(f"previous_tag=v{current}")
    print(f"release={'true' if release else 'false'}")
    print(f"first={'true' if first and release else 'false'}")


if __name__ == "__main__":
    main()
