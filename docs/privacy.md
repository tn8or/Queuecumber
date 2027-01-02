---
layout: page
ref: privacy
title: Privacy policy
nav_title: Privacy
permalink: /privacy.html
description: "Queuecumber collects no data about you: no account, no analytics and no tracking. What stays on your device and what is sent where."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

*Last updated 31 December 2026. Applies to Queuecumber version 1 and later, and to the test version for Android.*

**In short:** Queuecumber does not collect any data about you. There is no account, no analytics and no tracking. Your library stays on your devices unless you turn on sync. If you connect devices with a code, it passes through a Queuecumber server that can't read it.

## What stays on your device

Your subscriptions, listening history, play positions, queue, downloads and settings are stored on your device. The developer can never read them.

The queue is ranked on your device from your own listening history. Nothing about what you listen to is sent anywhere to do it. The history notes what you did with each episode and the context, such as how far in you were, the time of day, and whether you listened on the speaker, headphones or in the car, so the ranking can learn from it on your device.

**Episode topics** are found on your device from each episode's title and show notes, which the show's feed already sent. On devices with Apple Intelligence, Apple's on-device model does it; elsewhere, the system's built-in language analysis. No audio is used, and finding them sends nothing anywhere. If you turn on sync, the names of topics that come up in at least two episodes you've played are shared, encrypted, between your own devices. Which topics each episode has stays on the device.

**On Apple TV** the app works the same way, but streams episodes instead of downloading them. tvOS may clear an app's stored data when it needs space; with sync on, your library comes back from your own iCloud or your connected devices' encrypted data.

**Importing from Apple Podcasts** runs a Shortcut on your device that reads your Apple Podcasts subscriptions and hands the feed addresses to Queuecumber. iOS asks for your permission first. Nothing is sent anywhere in the process.

**Siri (optional).** If you let Siri play Queuecumber, the app tells iOS how many series you have and that you used the app to play, so Siri can choose the right app. When you ask Siri to play something in it, Siri gets the title of the episode and its series. Apple's privacy policy applies to Siri. Nothing is sent to the developer.

## What leaves your device, and to whom

Queuecumber only connects to the following, and only to do what you asked:

1. **Podcast hosts.** To check for new episodes, download them and show their artwork, your device contacts the servers that publish the shows you subscribe to, and the servers they keep their artwork on. Like any website, they see your IP address and which feed, episode or image is requested, along with the app name and version (such as `Queuecumber/1.0`). No cookies or identifiers are sent. Their own privacy policies apply.

   **Paid feeds** you add by address (for example from Patreon or Supporting Cast) work the same way. Their private address, and any login it contains, is only sent to that feed's own host.
2. **Podcast search.** When you search for a series, your search words are sent to the search provider you've chosen in settings:
   - **Podcast Index** (default): it receives the search words and your IP address, and keeps them in its logs for up to 90 days. See the [Podcast Index privacy policy](https://github.com/Podcastindex-org/legal/blob/main/PrivacyPolicy.md).
   - **Apple:** Apple's privacy policy applies.
   
   A search is only sent when you submit it, not while you type. No identifier, cookie or account is sent with it: Podcast Index also receives Queuecumber's API key, which is the same in every copy of the app and says nothing about you. Search results show no artwork, so no other server is contacted until you tap a result or subscribe to it. Tapping a result fetches that series' feed and artwork from its publisher, as subscribing does, to show its description and newest episodes. Private feed addresses are never searched for or sent to a search provider.
3. **iCloud (optional).** If you turn on sync, your library is stored in your own private iCloud database. Apple's privacy policy applies. The developer cannot read it.
4. **Connected devices (optional).** If you connect devices with a code, your library is encrypted on your device and stored on a Queuecumber server run on Cloudflare in the EU. The key is in the code and is never sent to the server, so neither the developer nor Cloudflare can read the content. The server stores a random group ID, random device IDs, file sizes and times. Cloudflare processes your IP address to answer the request and limit abuse; Queuecumber doesn't store it. Data is deleted when you choose **Delete Synced Data**, or after 12 months without use.

   The camera is only used to scan the code from your other device. No picture is stored or sent, and you can type the code instead.

**Sharing.** A link you share points to the share page on queuecumber.dk. The series' name and feed address are in the part after `#`, which a browser never sends to the website: the page reads them on the recipient's device. The site is hosted by GitHub Pages behind Cloudflare. Like any website, they see that the page was opened and from which IP address, but not what was shared. Private feed addresses are never shared.

All connections are encrypted (https). Feeds that are only available unencrypted (http) are not fetched. Queuecumber contains no analytics, advertising or tracking SDKs.

**Crash reports.** If you have chosen in iOS settings to share analytics with app developers, Apple may send the developer anonymous crash reports and usage statistics. That is Apple's opt-in, controlled in **Settings › Privacy & Security › Analytics & Improvements**; Queuecumber adds nothing to it.

**On Android** the app works the same way, with these differences:

- **Sync.** iCloud isn't available on Android. Connect your devices with a code instead, as described above.
- **Episode topics** are found by word analysis on the phone, or by Google's Gemini Nano model where the phone has it. The model runs on the phone. If it isn't there yet, Queuecumber asks Android to download it from Google. Nothing about your episodes or topics is sent to do this.
- **Google's libraries.** The app uses Google's own Android libraries. The one for Gemini Nano normally reports its use to Google; Queuecumber leaves out the part that sends those reports.
- **Backup.** If you use Android's backup, your library and settings are included only where the backup is encrypted with your screen lock, so Google can't read it. Downloads are never included.
- **Ratings.** Queuecumber may ask Google Play to show its rating window. Google Play shows it and receives your rating, and Google's privacy policy applies.
- **Crash reports.** If you have chosen in Android to share usage and diagnostics with Google, Google may show the developer anonymous crash reports. Queuecumber adds nothing to them.
- **Import from Apple Podcasts** isn't available on Android.

## Your control

- Turn sync off at any time, and remove your iCloud data with **Remove iCloud data** in settings. You can also delete it in iOS under **Settings › [your name] › iCloud › Manage Storage**.
- If you connected devices with a code, **Delete Synced Data** under **Profile** deletes the data from the server and stops sync on all of them. Your library stays on each device.
- Deleting the app removes your library from the device. It doesn't delete data on the sync server: use **Delete Synced Data** first, or it is deleted after 12 months without use.

The developer holds no data that can be linked to you. Synced data on the server is encrypted and has no name or address on it, so only your own devices can read or delete it.

## Children

Queuecumber doesn't collect data from anyone, children included.

## Changes

If this policy changes, the new version is published here with a new date, and the history is public in the [Queuecumber repository](https://github.com/tn8or/QueueCumber/commits/main/docs/privacy.md).

## Contact

Queuecumber is made by Tommy Eriksen, Denmark. Questions about this policy: [t@tommyeriksen.dk](mailto:t@tommyeriksen.dk).
