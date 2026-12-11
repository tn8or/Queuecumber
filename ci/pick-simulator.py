# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

"""Picks the simulator a CI job tests on.

Reads `xcrun simctl list devices available -j` on stdin and prints
"<runtime> <device type>", or nothing if there is no such simulator.

  iphone: an ordinary iPhone (iPhone 17, 17 Pro, ...) on a general
          runtime, the newest there is.
  duo:    iPhone Duo, on whichever runtime has it (it comes with a runtime
          of its own, such as iOS-27-2-iPhone19-4).
  ipad:   an iPad Pro or iPad Air on a general runtime, the newest there is.
  tv:     an Apple TV 4K on the newest tvOS runtime.
"""

import json
import re
import sys

kind = sys.argv[1]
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


if kind == "tv":
    matches = [
        (runtime, device["deviceTypeIdentifier"])
        for runtime, ds in devices.items()
        if "tvOS" in runtime
        for device in ds
        if device["name"].startswith("Apple TV 4K") and "1080p" not in device["name"]
    ]
else:
    wanted = {"iphone": ordinary, "duo": duo, "ipad": ipad}[kind]
    matches = [p for p in phones if wanted(*p)]
if matches:
    print(*matches[-1])
