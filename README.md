<p align="center"><img src="design/icon.svg" width="160" alt="Queuecumber icon: a cucumber slice with a play button at its centre"></p>

# Queuecumber

A podcast player for iPhone, iPad and Apple TV that guesses what you want to hear next. It learns from what you finish and skip, lines up the next episodes and downloads them for the car, all on your device, without selling you as the product.

## What it does

- **Builds your queue by itself.** New episodes are ranked by what you actually listen to: series you finish move up, series you skip early move down, and one spot goes to a series you haven't heard lately so the queue doesn't only feed itself. Reorder or skip anything, and the ranking learns from that too.
- **Finds episodes about what you like, across series.** Topics are worked out on your device from each episode's title and show notes. Up Next › Topics lists new episodes about topics you like, from any series.
- **Has it ready in the car.** The top of the queue downloads by itself, so CarPlay can play it without signal. CarPlay has Up Next, Topics, Latest and Library.
- **Picks up where you left off.** With sync on, pause on your phone and carry on on the iPad or Apple TV.
- **Brings your series along.** Import from Apple Podcasts with a Shortcut, or from any app with OPML, and export OPML whenever you like.
- **Looks at home on iOS.** A native SwiftUI interface in English and Danish, with audio and video podcasts, speed per series and a sleep timer.

## Privacy promise

All of the above happens on your device.

- **No telemetry.** No analytics, no crash-reporting SDKs, no third-party SDKs at all.
- **Your history stays yours.** Listening history and ranking live on your device.
- **Sync is optional.** Turn on iCloud sync to share your library across your devices. It uses your own private iCloud database, which the developer cannot read. Or connect devices with a code, Android too: everything is encrypted on the device, and the [sync server](sync-server/README.md) can't read it. Turn sync off and everything stays on the phone.
- **Wi-Fi only, if you want.** A single switch keeps sync and downloads off mobile data.
- **Open source**, so you can check all of the above.

The only network traffic is fetching the feeds and episodes you subscribe to, podcast search, and (if enabled) sync, through iCloud or the encrypted sync server.

## If it's free, am I the product?

No. It's just good old-fashioned open source. I built the podcast app I wanted for myself, and I hope it's useful to others too. No ads, and nobody else can read what you listen to, so there's nothing to sell.

## Status

Version 1 is out: get it free [on the App Store](https://apps.apple.com/app/id6842800112) for iPhone, iPad and Apple TV, with CarPlay. More at [queuecumber.dk](https://queuecumber.dk).

An Android version is in development on the [`android`](https://github.com/tn8or/QueueCumber/tree/android) branch. It isn't released yet.

**Want to test it?** Google needs at least 12 testers for 14 days in a row before the Android version can go on Google Play. If you have a phone with Android 10 or newer and listen to podcasts, email me at [t@tommyeriksen.dk](mailto:t@tommyeriksen.dk?subject=Android%20tester) with the Google account you'd test with, and I'll add you when the test starts. There's no start date yet.

## Building

Requires Xcode with the iOS 26 SDK or later and [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```sh
brew install xcodegen
xcodegen
open Queuecumber.xcodeproj
```

The Xcode project is generated from `project.yml` and is not checked in.

## Licence

[Mozilla Public License 2.0](LICENSE). Every source file carries the MPL header; please add it to new files too.
