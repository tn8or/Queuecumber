---
layout: page
ref: developers
title: Developers
permalink: /developers.html
description: "Queuecumber is open source under the MPL 2.0: how to build it, the architecture, translations and how the official builds are made."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

Queuecumber is open source under the [Mozilla Public License 2.0](https://github.com/tn8or/QueueCumber/blob/main/LICENSE). The code lives at [github.com/tn8or/QueueCumber](https://github.com/tn8or/QueueCumber).

## Translations

The app is in English and Danish: **[Translating Queuecumber]({{ '/localization.html' | relative_url }})**.

## Architecture

How the app is put together, the data model, sync design and download rules: **[Architecture]({{ '/ARCHITECTURE.html' | relative_url }})**.

## Building

You need Xcode with the iOS 26 SDK or later (and the tvOS platform, from Xcode › Settings › Components, for the Apple TV app), and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```sh
brew install xcodegen
xcodegen
open Queuecumber.xcodeproj
```

The Xcode project is generated from `project.yml` and isn't checked in.

The non-UI code is a Swift package, `QueuecumberKit`, which you can test on its own:

```sh
swift test --package-path QueuecumberKit
```

## Project layout

| Path | What |
|---|---|
| `Queuecumber/` | The app: SwiftUI views, player, CarPlay |
| `QueuecumberTV/` | The Apple TV app (in progress); it shares the app model and player with `Queuecumber/` |
| `QueuecumberKit/` | Feeds, storage, queue, downloads, sync, search, import |
| `sync-server/` | Server for encrypted sync across platforms (not in use yet) |
| `design/` | Icon source artwork |
| `docs/` | This site (Jekyll, published by GitHub Pages) |

## Building your own copy

If you ship a fork, please:

- use your own bundle identifier, iCloud container and `DEVELOPMENT_TEAM` (in `project.yml`);
- register your own free [Podcast Index](https://api.podcastindex.org) API key and put it in a git-ignored `Config/Secrets.xcconfig` (see `Config/Search.xcconfig` for the format). Without one, the app builds and runs, and only Apple search is available. The repository contains no key: Podcast Index's terms don't allow keys in open-source projects, so the official builds get theirs at build time;
- change the `User-Agent` to your app's name.

## Contributing

- Every source file starts with the MPL 2.0 header; please add it to new files.
- No analytics, crash reporting or other third-party SDKs.
- Pull requests run the full test suite in CI. The iPhone, iPad and iPhone Duo UI tests run on the project's own Mac, the Apple TV tests and the package tests on GitHub-hosted Macs (the `xcode-27` image), all at once; pull requests from forks run only on GitHub's Macs, after a maintainer approves the run. The repository variable `CI_RUNNER` sends every job to one place: `self-hosted` to the project's Mac, `github` to GitHub's. TestFlight and App Store screenshots run on the project's Mac only.

## App Store screenshots

The **Screenshots** workflow (Actions tab, run by hand) makes the App Store screenshots on the project's Mac: a 6.3-inch iPhone (1206 × 2622, the size App Store Connect requires), a 13-inch iPad and Apple TV 4K, in English and Danish. The app starts with `-ScreenshotSeed`, a made-up library of 16 invented series on different topics, each with its own style of original artwork (`Queuecumber/Resources/Screenshots`, drawn by `design/screenshot-art.py`), so no real subscription list is ever shown. A few older episodes count as heard, so the Topics list has topics to show. `ScreenshotTests` (and `TVScreenshotTests` on Apple TV) taps through the app, and the full-size PNGs come out as one artifact per device. The job fails if a screenshot is not a size App Store Connect takes. A last job, on a Linux runner, puts each one in a device outline on a coloured background with a caption above it (`ci/frame-screenshots.py`, captions in English and Danish in the script) and uploads that set as `app-store-screenshots-framed`, at the same sizes: that is the set for App Store Connect. A new screen needs a caption there, or the job fails. Started by hand, it first waits for CI on the same commit to finish (`ci/wait-for-ci.sh`, on a Linux runner) and runs only if CI passed, so it can be started while CI is still running.
