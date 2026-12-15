# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Picks the simulator a CI job tests on.

Reads `xcrun simctl list devices available -j` on stdin and prints
"<runtime> <device type>", or nothing if there is no such simulator.

  iphone: an ordinary iPhone on the newest general runtime: iPhone 17
          where it has one, so every Mac tests the same model.
  duo:    iPhone Duo, on whichever runtime has it (it comes with a runtime
          of its own, such as iOS-27-2-iPhone19-4).
  ipad:   an iPad Pro or iPad Air on a general runtime, the newest there is.
  tv:     an Apple TV 4K on the newest tvOS runtime.
  iphone-63:  a 6.3" iPhone (1206 x 2622) for the App Store's required
              "iPhone with Dynamic Island (medium display)" screenshots:
              iPhone 17 where there is one, else iPhone 17 Pro or 16 Pro.
  ipad-13:    the newest 13-inch iPad Pro, for 13" App Store screenshots.
"""

import json
import re
import sys

kind = sys.argv[1]


def version(runtime):
    """(27, 2) for ...SimRuntime.iOS-27-2 or ...SimRuntime.iOS-27-2-iPhone19-4."""
    m = re.search(r"SimRuntime\.[A-Za-z]+-([0-9]+(?:-[0-9]+)*)", runtime)
    return tuple(int(x) for x in m.group(1).split("-")) if m else ()


devices = json.load(sys.stdin)["devices"]
phones = [
    (runtime, device["deviceTypeIdentifier"])
    for runtime, ds in devices.items()
    if "iOS" in runtime
    for device in ds
    if device["name"].startswith(("iPhone", "iPad"))
]


def ordinary(runtime, device_type):
    return (
        re.search(r"SimRuntime\.iOS-[0-9-]+$", runtime) is not None
        and re.search(r"SimDeviceType\.iPhone-[0-9]+(-Pro|-Pro-Max|-Plus|-Air)?$", device_type) is not None
    )


def duo(runtime, device_type):
    return re.search(r"SimDeviceType\.iPhone-Duo", device_type) is not None


def ipad(runtime, device_type):
    return (
        re.search(r"SimRuntime\.iOS-[0-9-]+$", runtime) is not None
        and re.search(r"SimDeviceType\.iPad-(Pro|Air)", device_type) is not None
    )


def iphone_63(runtime, device_type):
    return ordinary(runtime, device_type) and device_type.endswith(
        ("SimDeviceType.iPhone-17", "SimDeviceType.iPhone-17-Pro", "SimDeviceType.iPhone-16-Pro")
    )


def ipad_13(runtime, device_type):
    return (
        re.search(r"SimRuntime\.iOS-[0-9-]+$", runtime) is not None
        and re.search(r"SimDeviceType\.iPad-Pro-13-inch", device_type) is not None
    )


if kind == "tv":
    matches = [
        (runtime, device["deviceTypeIdentifier"])
        for runtime, ds in devices.items()
        if "tvOS" in runtime
        for device in ds
        if device["name"].startswith("Apple TV 4K") and "1080p" not in device["name"]
    ]
else:
    wanted = {
        "iphone": ordinary,
        "duo": duo,
        "ipad": ipad,
        "iphone-63": iphone_63,
        "ipad-13": ipad_13,
    }[kind]
    matches = [p for p in phones if wanted(*p)]
# Oldest runtime first, so the last match is on the newest runtime: simctl
# doesn't list runtimes in version order (GitHub's Macs list tvOS 27.0
# after 27.2, where Xcode 27.2 at times fails to test on 27.0).
matches.sort(key=lambda p: version(p[0]))
if kind == "iphone":
    # The same iPhone on every Mac: GitHub's images also carry newer
    # models (iPhone 18 Pro), whose slider drags land elsewhere.
    newest = matches[-1][0] if matches else None
    same = [p for p in matches if p[0] == newest and p[1].endswith("SimDeviceType.iPhone-17")]
    matches = same or matches
if kind == "iphone-63":
    # iPhone 17 first, on the newest runtime that has one of the three.
    newest = matches[-1][0] if matches else None
    on_newest = [p for p in matches if p[0] == newest]
    matches = [p for p in on_newest if p[1].endswith("SimDeviceType.iPhone-17")] or on_newest
if matches:
    print(*matches[-1])
