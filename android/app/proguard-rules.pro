# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at https://mozilla.org/MPL/2.0/.

# ML Kit creates its component registrar by name, through the constructor
# without arguments. Its own rule keeps the class only, and R8 then drops the
# constructor: ML Kit starts with no components and fails on first use
# (Google Play build 102 closed as it opened).
-keep class * implements com.google.firebase.components.ComponentRegistrar { void <init>(); }
