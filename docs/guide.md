---
layout: page
ref: guide
title: User guide
permalink: /guide.html
description: "How to use Queuecumber: find and subscribe to podcast series, import from Apple Podcasts or OPML, how Up Next is ranked, downloads, sharing and sync between devices."
---
<!-- This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/. -->

## Finding series

Tap **+** (Add Series) and search by name. The search goes to Podcast Index, or to Apple if you choose that in **Profile › Search**; only your search words are sent. Tap a result to see its description and newest episodes, and subscribe from there, or tap **+** next to it to subscribe straight away. You can also paste a series' feed address, or import an OPML file from another podcast app.

## Bringing your series from Apple Podcasts

Apple Podcasts has no export button, so Queuecumber uses a Shortcut:

1. In Queuecumber, tap **+** and choose **Import from Apple Podcasts**. Add the Shortcut it offers (also [here](https://www.icloud.com/shortcuts/f341372a37d347f0bddfe3d73813dc7d)), or make it yourself from three actions, as the screen shows: **Get Podcasts from Library**, **Get Details of Podcasts** (Feed URL), then Queuecumber's **Import Series**.
2. Run it. iOS asks whether the Shortcut may share your podcasts with another app. Choose **Allow once** or **Always allow**.
3. Queuecumber opens with the list and subscribes to every series.

Everything happens on your iPhone. The list goes straight from Apple Podcasts to Queuecumber.

You can also import or export a standard OPML file to move to or from any other podcast app: import it under **+**, export it with **Export Series as OPML** at the bottom of **Library**. The export includes private feed addresses, so only share it with apps you trust.

## How the queue is built

Your queue ranks new and unfinished episodes by a few simple rules:

- **Series you finish** move up. **Series you skip** early move down. Skipping near the end, or switching to another episode halfway through, counts for nothing.
- **Something different:** the 5th place in Up Next goes to a series you haven't listened to lately, so the queue doesn't only feed itself.
- **Newer episodes** rank higher. Daily news series fade faster than weekly ones.
- **Episodes you've started** stay near the top. For serial series, the next episode follows the last one you finished.

Use **Play Next**, **Play Last**, **Skip** or **Less From This Series** to change the order by hand: your changes stay put and also teach the ranking.

**Autoplay** (on or off) decides whether the next episode starts by itself.

### Series, Topics and Suggestions

Up Next has three lists:

- **Series** is your queue, as above. Downloads, autoplay and CarPlay follow it.
- **Topics** holds new episodes about topics you like, from any series. Each episode's topics are found on your device from its title and show notes, and show under it. A topic counts as liked once you've finished episodes about it from at least two series.
- **Suggestions** holds the newest episode of each series you haven't listened to lately.

Playing from Topics or Suggestions counts as picking the episode yourself. Swipe right or long press to add it to your queue.

## Profile

The **Profile** tab has every setting, and **Your Topics**: the topics that came up in at least two episodes you've played, the most recent first, with how many episodes had each. **All Topics** also has those of a single episode. Tap a topic to see the episodes of your series about it, or to search for new series about it (only the topic is sent, to the search provider you chose). Your topics are found on your device. With sync on, the names of topics from at least two episodes follow you to your other devices.

## Playing by voice

"Podcasts" on its own plays the top of Up Next. Name one of your series instead, and that series plays: its first episode in Up Next, or its newest one you haven't finished.

**On iPhone, iPad and in CarPlay**

1. Let Siri use the app: tap **Let Siri Play Queuecumber** in **Profile**, or say *"Hey Siri, start Queuecumber"* and say yes when Siri asks. Until then, Siri may open another app, even when you say Queuecumber.
2. Say *"Hey Siri, play podcasts"*. If Siri asks which app, choose Queuecumber. From then on, *"play podcasts"* usually goes straight to Queuecumber. Siri decides this, not the app.
3. To hear one series, say *"Hey Siri, play [series] in Queuecumber"*.

If Siri keeps choosing another app, make your own phrase: in Apple's **Shortcuts** app, tap **+**, add Queuecumber's action **Play Up Next**, and name the shortcut what you want to say, such as *Podcast time*.

**On an Android phone**

Say *"Hey Google, open Queuecumber"* and tap play. Gemini can't start Queuecumber's podcasts itself yet: it offers only a few large services, such as Spotify and YouTube Music, even when you say Queuecumber. Gemini decides this, not the app.

**In Android Auto**

Say *"Hey Google, play podcasts on Queuecumber"* or *"play [series] on Queuecumber"*. Do name the app, or the assistant chooses one for you. If it still picks another app, open Queuecumber on the car's screen.

## Downloads

- **Auto-download** (on by default) keeps the top 5 of your queue downloaded.
- Per series you can choose **Follow the queue**, **Always download** (with a maximum number of episodes, 3 by default) or **Never download**.
- A **storage cap** (5 GB by default) limits the total. When it's full, fewer episodes are downloaded; nothing in your top 5 is deleted to make room.
- **Only on Wi-Fi** keeps downloads off mobile data. While you are on mobile data, an episode waiting for Wi-Fi shows a Wi-Fi symbol instead of a spinner. Episodes still stream.

Downloads clean up after themselves:

| Download | Removed |
|---|---|
| From the queue | 24 h after it's played, skipped, or drops below the top 5 (it stays if it climbs back within those 24 h) |
| Manual, or from an "Always download" series | 24 h after it's played |
| Manual or "Always", never played | Kept, unless **Keep manual downloads for X days** is on (7 days by default) |
| From a series you unsubscribed from | 24 h after unsubscribing, so you can undo it |

## Sharing series and episodes

Tap the share button on a series' page, or in Now Playing, or long-press an episode and choose **Share Episode**. The link opens a page on queuecumber.dk with buttons for Apple Podcasts, Overcast, Pocket Casts and Castro, and the RSS feed address to copy into any other app. If the person you send it to has Queuecumber, the link opens straight in the app, ready to follow. The series' name and feed address are in the part of the link after `#`, which browsers never send to the website: the page reads them on the recipient's device. Private feeds (paid or members-only) are never shared this way; at most their website or episode page is, so your login or access token stays yours.

## "Not available securely"

Queuecumber only connects over encrypted connections. If a series' feed is only offered over plain `http://`, Queuecumber tries the secure address instead. If the host doesn't offer a secure connection there, the series is marked **Not available securely** and isn't updated. If the secure address answers with an error instead, the series is shown as broken, like any feed that stops working. Ask the series' host to offer an https feed.

## Sync between devices

Sync is optional, and there are two ways. Each device uses one of them.

**iCloud** is the simple choice when all your devices are from Apple. When it's on, your subscriptions, listening positions and listening history follow you between your devices. It uses your own private iCloud storage, which the developer cannot read.

**A code** connects iPhone, iPad, Apple TV and Android, with no account. Everything is encrypted on the device before it goes to Queuecumber's sync server, which can't read it.

1. On the first device, open **Profile** and tap **Start Sync**, then **Connect Another Device**. It shows a QR code and the same code as text.
2. On the other device, open **Profile**, tap **Connect to Another Device**, and scan the QR code or type the code.

The two libraries are combined; where they differ, the newest change wins. Anyone with the code can read your synced data, so keep it to yourself. If you lose a device, choose **Delete Synced Data** and start again with a new code. Lose every device and the code, and nobody can open the synced data.

**Apple TV** has no camera, so there it's the other way round: open **Profile** on the TV, choose **Connect to Your Phone**, and on a phone that already syncs tap **Connect Another Device**, then **Scan Code on Apple TV**.

**Share Up Next between devices** is one choice for all your devices:

- **Off** (default): each device ranks its own queue. It still learns from everything you hear on your other devices.
- **On:** all your devices play from one queue, the one on the device where you turn it on. It includes your manual changes and pins.

Downloads and all other settings stay on each device.
