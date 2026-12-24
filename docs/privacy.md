---
layout: page
ref: privacy
title: Privacy policy
nav_title: Privacy
permalink: /privacy.html
description: "Queuecumber collects no data about you: no account, no analytics, no tracking and no Queuecumber server. What stays on your device and what is sent where."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

*Last updated 7 December 2026. Applies to Queuecumber version 1 and later.*

**In short:** Queuecumber does not collect any data about you. There is no account, no analytics, no tracking and no Queuecumber server.

## What stays on your device

Your subscriptions, listening history, play positions, queue, downloads and settings are stored on your device. The developer never receives them.

The queue is ranked on your device from your own listening history. Nothing about what you listen to is sent anywhere to do it. The history notes what you did with each episode and the context, such as how far in you were, the time of day, and whether you listened on the speaker, headphones or in the car, so the ranking can learn from it on your device.

**Episode topics** are found on your device from each episode's title and show notes, which the show's feed already sent. On devices with Apple Intelligence, Apple's on-device model does it; elsewhere, the system's built-in language analysis. No audio is used, and finding them sends nothing anywhere. If you turn on sync, the names of topics that come up in at least two episodes you've played are shared, encrypted, between your own devices. Which topics each episode has stays on the device.

**On Apple TV** the app works the same way, but streams episodes instead of downloading them. tvOS may clear an app's stored data when it needs space; with iCloud sync on, your library comes back from your own iCloud.

**Importing from Apple Podcasts** runs a Shortcut on your device that reads your Apple Podcasts subscriptions and hands the feed addresses to Queuecumber. iOS asks for your permission first. Nothing is sent anywhere in the process.

## What leaves your device, and to whom

Queuecumber only connects to the following, and only to do what you asked:

1. **Podcast hosts.** To check for new episodes, download them and show their artwork, your device contacts the servers that publish the shows you subscribe to, and the servers they keep their artwork on. Like any website, they see your IP address and which feed, episode or image is requested, along with the app name and version (`Queuecumber/1.0`). No cookies or identifiers are sent. Their own privacy policies apply.

   **Paid feeds** you add by address (for example from Patreon or Supporting Cast) work the same way. Their private address, and any login it contains, is only sent to that feed's own host.
2. **Podcast search.** When you search for a series, your search words are sent to the search provider you've chosen in settings:
   - **Podcast Index** (default): it receives the search words and your IP address, and keeps them in its logs for up to 90 days. See the [Podcast Index privacy policy](https://github.com/Podcastindex-org/legal/blob/main/PrivacyPolicy.md).
   - **Apple:** Apple's privacy policy applies.
   
   A search is only sent when you submit it, not while you type. No identifier, cookie or account is sent with it: Podcast Index also receives Queuecumber's API key, which is the same in every copy of the app and says nothing about you. Search results show no artwork, so no other server is contacted until you tap a result or subscribe to it. Tapping a result fetches that series' feed and artwork from its publisher, as subscribing does, to show its description and newest episodes. Private feed addresses are never searched for or sent to a search provider.
3. **iCloud (optional).** If you turn on sync, your library is stored in your own private iCloud database. Apple's privacy policy applies. The developer cannot read it.

**Sharing.** A link you share points to the share page on queuecumber.dk. The series' name and feed address are in the part after `#`, which a browser never sends to the website: the page reads them on the recipient's device. The site is hosted by GitHub Pages behind Cloudflare. Like any website, they see that the page was opened and from which IP address, but not what was shared. Private feed addresses are never shared.

All connections are encrypted (https). Feeds that are only available unencrypted (http) are not fetched. Queuecumber contains no third-party SDKs.

**Crash reports.** If you have chosen in iOS settings to share analytics with app developers, Apple may send the developer anonymous crash reports and usage statistics. That is Apple's opt-in, controlled in **Settings › Privacy & Security › Analytics & Improvements**; Queuecumber adds nothing to it.

## Your control

- Turn sync off at any time, and remove your iCloud data with **Remove iCloud data** in settings. You can also delete it in iOS under **Settings › [your name] › iCloud › Manage Storage**.
- Deleting the app removes everything stored on the device.

Because the developer holds no data about you, there is nothing to request, export or delete from the developer's side.

## Children

Queuecumber doesn't collect data from anyone, children included.

## Changes

If this policy changes, the new version is published here with a new date, and the history is public in the [Queuecumber repository](https://github.com/tn8or/QueueCumber/commits/main/docs/privacy.md).

## Contact

Queuecumber is made by Tommy Eriksen, Denmark. Questions about this policy: [t@tommyeriksen.dk](mailto:t@tommyeriksen.dk).
