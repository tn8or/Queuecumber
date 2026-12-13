#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Checks that every string the app shows has a Danish translation.

The build extracts each localizable string (SwiftUI literals,
String(localized:), LocalizedStringResource) into .stringsdata files. This
compares them with the String Catalog and fails when a string has no Danish
translation, or when a translation's placeholders don't match its key.

Usage: check-localizations.py DERIVED_DATA TARGET [TARGET...]
"""

import glob
import json
import os
import re
import sys

CATALOG = "Queuecumber/Resources/Localizable.xcstrings"
LANGUAGE = "da"
PLACEHOLDER = re.compile(r"%(?:\d+\$)?(?:lld|ld|d|@|lf|f|%)|\$\{\w+\}")


def placeholders(text):
    """The kinds of placeholder in a string, ignoring their positions."""
    found = [re.sub(r"\d+\$", "", p) for p in PLACEHOLDER.findall(text)]
    return sorted(p for p in found if p != "%%")


def translations(entry):
    """Every Danish value of a catalog entry, plural variants included, each
    with whether it is a variant (a variant such as "one" may leave out the
    number)."""
    loc = entry.get("localizations", {}).get(LANGUAGE)
    if not loc:
        return []
    values = []
    if "stringUnit" in loc:
        values.append((loc["stringUnit"], False))
    for kind in loc.get("variations", {}).values():
        for variant in kind.values():
            if "stringUnit" in variant:
                values.append((variant["stringUnit"], True))
    return values


def extracted_keys(derived_data, targets):
    keys = {}
    files = []
    for target in targets:
        pattern = os.path.join(
            derived_data, "Build", "Intermediates.noindex", "**",
            f"{target}.build", "**", "*.stringsdata",
        )
        # The project's own folder is also "<name>.build" and holds every
        # target, so the app's pattern matches the TV target's files too:
        # keep a file only if the innermost ".build" folder is the target's.
        for path in glob.glob(pattern, recursive=True):
            builds = [part for part in path.split(os.sep) if part.endswith(".build")]
            if builds and builds[-1] == f"{target}.build":
                files.append(path)
    files = sorted(set(files))
    # The CI Mac keeps DerivedData between runs, and a target can have
    # several build variants there (simulator, device, architectures). Read
    # only the newest extraction of each source file, so the strings an
    # older build found in it don't come back after they were changed.
    newest = {}
    for path in files:
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        source = data.get("source") or path
        # Skip what an earlier build left behind for a file this checkout
        # doesn't have.
        if data.get("source") and not os.path.exists(source):
            continue
        mtime = os.path.getmtime(path)
        # Skip an extraction older than its source file: another branch's
        # build left it, and this checkout has since rewritten the file.
        if data.get("source") and mtime < os.path.getmtime(source):
            continue
        if source not in newest or mtime > newest[source][0]:
            newest[source] = (mtime, data)
    for source, (_, data) in sorted(newest.items()):
        for table, entries in data.get("tables", {}).items():
            if table != "Localizable":
                continue
            for item in entries:
                keys.setdefault(item["key"], os.path.basename(source))
    return files, keys


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    derived_data, targets = sys.argv[1], sys.argv[2:]
    with open(CATALOG, encoding="utf-8") as f:
        catalog = json.load(f)["strings"]

    files, keys = extracted_keys(derived_data, targets)
    if not files:
        print(f"::error::No .stringsdata files for {', '.join(targets)} in {derived_data}. "
              "Is SWIFT_EMIT_LOC_STRINGS on?")
        return 1
    if not keys:
        print("::error::The build extracted no localizable strings.")
        return 1
    print(f"{len(keys)} localizable strings in {len(files)} files of {', '.join(targets)}.")

    problems = 0
    for key, source in sorted(keys.items()):
        entry = catalog.get(key)
        if entry is not None and entry.get("shouldTranslate") is False:
            continue
        values = translations(entry or {})
        if not values:
            print(f"::error::No Danish translation for {key!r} ({source}). "
                  f"Add it to {CATALOG}.")
            problems += 1
            continue
        for unit, is_variant in values:
            have, want = placeholders(unit["value"]), placeholders(key)
            if is_variant:
                ok = all(have.count(p) <= want.count(p) for p in have)
            else:
                ok = have == want
            if not ok:
                print(f"::error::Danish {unit['value']!r} has other placeholders than {key!r}.")
                problems += 1

    unused = sorted(set(catalog) - set(keys))
    for key in unused:
        # Notice only: the catalog is shared by the iPhone and Apple TV apps,
        # and each build checks only its own strings.
        print(f"Not used by {', '.join(targets)}: {key!r}")

    if problems:
        print(f"{problems} localization problem(s).")
        return 1
    print("Every string has a Danish translation.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
