# Queuecumber architecture

Status: **proposal, awaiting approval.** Decisions already made are referenced by their itsaplan issue (POD-n).

## Constraints

- iPhone, iPad and CarPlay, iOS/iPadOS 26+ (current and previous major), SwiftUI. The iPad app also runs on Apple silicon Macs ("Designed for iPad").
- Apple TV (tvOS 26+) is planned: `QueuecumberKit` builds for tvOS too. Apple TV apps only get cache storage, so downloads there are small or skipped, and there's no CarPlay or Picture in Picture.
- UI in English to start; all strings localisable from day one.
- Everything works offline and on-device. No Queuecumber server.
- No analytics, crash reporting or other third-party SDKs. The only planned dependency is [GRDB](https://github.com/groue/GRDB.swift) (MIT).
- Optional iCloud sync (POD-1). Turning it off must leave a fully working app.
- Open source, MPL 2.0.

## Modules

One local Swift package, `QueuecumberKit`, holds everything that isn't UI, so it can be tested without a simulator UI:

| Target | Responsibility |
|---|---|
| `Storage` | GRDB database, schema migrations, record types |
| `Feeds` | Fetch and parse RSS/Atom + Podcasting 2.0 tags, conditional GET, URL normalisation |
| `Queue` | Ranking and queue maintenance (pure functions over records) |
| `Playback` | `PlaybackController` over a `PlayerEngine` protocol: position, played state, speed, sleep timer, listening events |
| `Downloads` | Background `URLSession`, download policy, storage cap, cleanup |
| `Artwork` | Show and episode artwork: fetched once over https, scaled to 1000 px, kept as JPEG in the Caches folder |
| `Sync` | `CKSyncEngine` mapping between local records and CloudKit |
| `Search` | Podcast Index / Apple search clients (POD-11) |
| `Topics` | Episode topics from title and show notes: NaturalLanguage everywhere, Foundation Models where Apple Intelligence is on (see "Episode topics") |
| `Feeds` (import) | OPML and pasted-list import (`FeedListImport`, POD-2) and OPML export (`OPMLExport`, POD-18) |

The Android app (`android/`, in progress, POD-31) follows the same rules in Kotlin: its `core` module is the counterpart of this package. Both test against the same data in `shared-tests/` (keys, feed parsing, import and export, share links, search requests), so the two can't drift apart.

The app target holds SwiftUI views, the player, and the CarPlay scene. The Apple TV target (`QueuecumberTV`, in progress) has its own screens and shares the app model, the player and Now Playing with it; CarPlay, Picture in Picture, the orientation lock, imports and downloads stay iPhone-only. CI runs the package tests on tvOS and the TV app's UI tests on an Apple TV simulator, driven with the Siri Remote, on every pull request that can change the Apple apps (one only to the Android app or the website skips these jobs, see `ci/changes.py`). On TV the database lives in the caches folder, the only storage tvOS gives apps, and may be cleared while the app isn't running; it then starts empty and iCloud sync (with the engine state, kept in the same database) brings the library back. The first launch on TV asks to turn sync on, with Up Next shared. It also holds the Shortcuts action **Import Series** (`ImportShowsIntent`), which the Apple Podcasts Shortcut feeds with the Feed URL of every show in the Podcasts library, as Apple Podcasts has no export. It opens the app and imports them as a pasted list would; nothing leaves the device.

**Player:**
- Built on `AVPlayer`, with Now Playing and remote commands. It plays audio and video episodes; video gets an inline player and Picture in Picture.
- On an iPhone Duo standing half folded like a small laptop, the player puts the video or artwork above the fold and everything else below it (`Fold.swift`). The system reports the fold as a reserved region from iOS 27.1. Half folded like a book, the system moves the whole player to one half. `FoldUITests` folds the simulator's hinge, which takes Xcode 27.3; with an older one, or on another device, it skips.
- CarPlay is audio-only by Apple's rules, so a video episode plays its sound in the car.
- v1: playback speed per show (0.5–3×) and a sleep timer (a set time, or the end of the episode).
- Playback logic lives in the `Playback` module (`PlaybackController`), behind a small `PlayerEngine` protocol, so it's tested without a device and shared by iPhone, iPad and Apple TV. Defaults:
  - **autoplay off**: when an episode ends, the next one in the queue is loaded but waits;
  - a seek (scrubbing or skipping) pauses until the new position has loaded, with a spinner over a video, then plays on; a seek lands on the exact time, not the nearest keyframe;
  - back **15 s**, forward **30 s**; headphone/car/lock-screen next and previous skip time, or (a setting) episodes;
  - an episode counts as **played** in its last **120 s** (episodes over 10 minutes) or past **90 %**. It then leaves the queue and starts from the top next time.
  - **at launch** the episode played last is loaded again, paused at its position, so play on the lock screen, headphones or in the car continues it. That's the most recently played episode that's started, not finished, of a show still followed, and wasn't left with a skip or taken out of Up Next. With sync on, a newer play from another device replaces what's loaded, while the app is in front or as it comes to the front, if nothing is playing and nothing was done in the player here since. It needs no record of its own: it's read from the synced `playState` (`lastPlayedAt`) and listening events.
- Audio goes through an audio-processing tap from the start, so silence trimming and volume levelling can be added later without rebuilding the player.

**Playing by voice** (POD-49): one set of rules (`VoiceRequest`, checked on both platforms by `shared-tests/voice/`) turns what was said into Up Next, one of the user's series, or nothing known.
- iPhone has three routes. The App Shortcut (`PlayUpNextIntent`) works from install, but Apple requires the app's name in its phrases. SiriKit's `INPlayMediaIntent`, handled in the app (`PlayMediaHandler`), is what puts Queuecumber among the apps Siri chooses from for a plain "Play podcasts"; it needs the Siri capability and the user's permission.
- The third is for the new Siri of iOS 27 (POD-50), through Apple's `.audio` App Intents schemas (`PlayAudioIntent`): Siri asks for what fits (`VoiceItemQuery`), gets a series or the first episode in Up Next, and plays it or adds it to Up Next. It needs neither the capability nor the permission. Apple offers the new Siri only in some languages (Danish not among them) and not on iPhone and iPad in the EU (December 2026), so the SiriKit route stays. Apple doesn't say which one the new Siri uses for an app with both; asking for the episode that's already playing does nothing, so a request that came both ways plays once.
- Android gets a search from the car or the assistant through the media session, or as `MEDIA_PLAY_FROM_SEARCH`. A name that fits no series plays Up Next there, as Android recommends; on iPhone Siri says it can't. On the phone, Gemini doesn't pass the request on: tested on a Galaxy S26 with the app from Google Play (January 2027), it offered only Spotify and YouTube Music, even with Queuecumber named.
- `CFBundleSpokenName` spells the iPhone app's name by sound in each language, as Siri read "Queuecumber" badly in Danish.
- Which app is meant when none is named is the assistant's choice on both.

The feed parser is our own, built on Foundation's `XMLParser`, rather than a third-party feed library.

## Data model

All IDs are deterministic, so two devices create the same IDs for the same show and episode without talking to each other:

- podcast key = SHA-256 of the normalised feed URL;
- episode key = podcast key + SHA-256 of the item `<guid>`. If there is no GUID, the enclosure URL is used instead.

| Table | Key fields | Synced |
|---|---|---|
| `podcast` | key, feedURL, title, author, artworkURL, podcastGUID, etag, lastModified, lastRefreshAt, **downloadPolicy** (`followQueue` / `always` / `never`), **alwaysMaxEpisodes** (default 3), **playbackSpeed** (default 1.0), subscribedAt | Subscription, title, downloadPolicy, alwaysMaxEpisodes and playbackSpeed |
| `episode` | key, podcastKey, guid, title, publishedAt, duration, enclosureURL, enclosureLength, mimeType, summary, artworkURL (the episode's own image; the show's is used when empty), showNotes (`content:encoded`), keywords (`itunes:keywords` and `<category>`) | **No.** Rebuilt from the feeds on each device |
| `episodeTopics` | episodeKey, topics, summary (no longer filled), source (`model` / `language`), tagger, textHash, taggedAt | **No.** Derived on each device (see "Episode topics") |
| `confirmedTopic` | id (SHA-256 of the topic's name in lower case), name, confirmedAt, here (this device's own history confirms it; device-local) | id and name |
| `playState` | episodeKey, position, completedAt, lastPlayedAt | Yes |
| `listeningEvent` | id, episodeKey, podcastKey, kind (`started`, `finished`, `skipped`, `abandoned`, `removedFromQueue`, `movedUp`, `movedDown`, `dismissed`: "Skip This Episode", `switched`: left unfinished for another episode), at, position; context (see below): duration, source, queuePosition, queueReason, speed, route, device, timeZone, heard, skippedForward | Yes (append-only) |
| `queueEntry` | episodeKey, position, origin (`auto` / `manual`), pinned, reason (why the ranking put it there; device-local) | Only in shared-queue mode (see Sync), without reason |
| `download` | episodeKey, state, localFile, bytes, origin (`auto` / `manual`), finishedAt | **No.** Device-local |

### Listening context

Each listening event also records its context, so later on-device learning can find deeper patterns (time of day, commute, show fatigue) without a new schema. Every field is optional: older events, and events from older app versions, don't have it.

- **duration**: the episode's length, so position reads as a share heard.
- **source**: where the user did it: `upNext`, `latest`, `show`, `player`, `carPlay`, `remote` (headphones, lock screen, car buttons), `automatic` (an episode ended), `other`. For `finished`, where the episode was started.
- **queuePosition** and **queueReason**: its place in Up Next at the time, and why it was there (`new`, `favouriteShow`, `inProgress`, `pinnedShow`, `explore`, `manual`). Recording the reason lets learning tell the user's own choices from the ranking's suggestions.
- **speed**, **route** (`speaker`, `headphones`, `bluetooth`, `carPlay`, `airPlay`, `other`), **device** (`phone`, `pad`, `tv`, …) and **timeZone**, so `at` reads as local time.
- **heard** and **skippedForward**: seconds of the episode actually played, and seconds jumped forward (skip buttons, scrubbing), since it was opened this time. Position alone can't tell an episode heard to 80 % from one scrubbed to 80 %. Not on `started`.

Raw events are kept: they're small, and learning needs them. A value a newer app version sends that this one doesn't know is left out, and the event is kept.

Device settings (Wi-Fi only, auto-download, X, cap, manual-download expiry, autoplay, search provider, sync on/off) live in `UserDefaults` and are not synced.

## Sync (when enabled)

- Off until the user turns it on on the Profile tab (as the privacy policy says).
- `CKSyncEngine` against the user's **private** database, in a custom zone `Library`. CloudKit container: `iCloud.dk.queuecumber.app`. Schema: `cloudkit/schema.ckdb`; setup in `docs/icloud.md`.
- Every field is stored encrypted (`encryptedValues`): paid feed addresses carry their token, and the history is private.
- **When changes arrive:** CloudKit sends a silent push when another device saves a change (`aps-environment`, `remote-notification` background mode), and the engine fetches it. The app also checks when it comes to the front and in background refresh, as pushes can be delayed or dropped.
- Record types: `Subscription`, `PlayState`, `ListeningEvent`, `SharedQueue`, `ConfirmedTopic`, `Setting`. Episodes are never uploaded; each device rebuilds them from the feeds.
- **Queue mode is one setting for all the devices** (`Library.sharesQueue`, the `Setting` record `shareQueue`). It syncs, so switching it on one device switches it on all.
  - **Shared queue:** all the devices use one queue. Turning it on makes the queue on that device the shared one; the others replace theirs with it when they hear about the setting. That queue is a single `SharedQueue` record holding the ordered episode keys, manual edits and pins. Whichever device re-ranks or edits it writes the new order.
  - **Separate queue** (default): each device keeps its own queue, ranked locally. Listening history still syncs, so the show affinity is learnt from everything you hear, while the order and manual edits stay on this device.
- **Change tracking:** SQLite triggers note every change to a synced row in a `syncChange` table, whichever code made it. Changes that came from iCloud are applied with tracking switched off, so they aren't sent back. Columns that only describe the feed (title, validators, refresh status) don't count as changes.
- **Conflicts:** the later change wins, per record, by when the change was made on the device. A change waiting to be sent that is newer than the one coming in is kept and sent instead.
  - `PlayState`: in practice the most recent play wins.
  - `Subscription`: the subscription and the user's settings (download policy, max episodes, speed) travel as one record.
  - `ListeningEvent`: append-only, so it cannot conflict.
  - `ConfirmedTopic`: a name, so there is nothing to conflict. A device that no longer confirms a topic itself deletes it; one that still does puts it back.
  - `Setting`: the later choice wins. A device that joins a group takes the group's settings.
  - `SharedQueue`: last writer wins for the order. A device whose own edit lost keeps its manual places that the shared queue lacks and sends the merged queue back, so a manual change is never silently dropped.
- **First sync:** everything on the device is queued, dated by when it actually happened (last play, event time), so newer data already in iCloud still wins.
- Growth: listening events are a few hundred bytes each and are kept whole, locally and in CloudKit, for later on-device learning. The ranking only reads the last 180 days.
- Turning sync off stops the engine and keeps local data. A separate "Remove iCloud data" button deletes the zone.

### Sync Between Devices (without iCloud)

For people with both iPhone and Android devices: the devices form a group and sync through a small server (`sync-server/`) that only stores encrypted files. A device uses either this or iCloud, as there is one list of changes to send.

- **No account.** The first device makes a random 32-byte secret (`SyncSecret`) and shows it as a QR code and a code to type. The encryption key and the server's access token both come from it (HKDF), so the server never sees the key. The secret is kept in the keychain, on this device only.
- **Files, not records.** `GroupSync` appends change files (`SyncCodec`, JSON sealed with AES-256-GCM, the file's name bound to it) and reads the other devices' files in order. When its own pile up it writes one full copy and deletes them. `RemoteFolder` is what it needs from a server; `ServerFolder` is ours.
- **Conflicts** follow the rules above. As the server can't compare records, each device remembers the version (change time) it has of every record, in `syncRecord`, and ignores older ones (`Library.applyIfNewer`).
- **When:** no push. It syncs when the app comes to the front or leaves it, 3 seconds after changes (2 minutes while playing; pausing sends the position at once), and with the background refresh (`AppModel+GroupSync.swift`).
- **The same on Android.** `shared-tests/sync` holds keys, codes, a sealed file, pairings with a TV, a change file and cases for sharing Up Next that both apps' tests read. Changing the format means changing both apps.
- **Apple TV** has no camera, so it shows the code and the phone scans it (`WaitingDevice`, `DeviceInvitation`). The code is a one-time public key, and the phone leaves the group's secret on the server sealed to it, so the secret is never on the TV's screen. A TV can only join a group, not start one. Known limit, as with other codes on a TV screen: someone who sees the code before the owner scans it can put the TV in a group of their own and so read what the TV syncs. A code works once and for ten minutes, and the owner's phone then says it couldn't connect the TV.

## Feed refresh

- Conditional GET (`ETag` / `If-Modified-Since`), with a per-show backoff:
  - a show is fetched at most every 15 minutes;
  - a show with no new episode for 30 days, at most once a day;
  - a broken or insecure-only feed is retried every 6 hours;
  - a host that can't be reached (offline, timeout) is retried after 15 minutes, without counting as a refresh.

  Pull to refresh ignores the backoff. Four feeds are fetched at a time.
- Triggers: app open, CarPlay connect, `BGAppRefreshTask` (iOS decides the timing), and pull to refresh.
- A refresh that is cut short shows no error and isn't held against the shows it was fetching. One that fails (a database error, say) shows a message and logs the cause (category `refresh`); the next one that gets through removes the message. The rules are in `RefreshEnd`, on both platforms.
- **No cleartext.** A plain `http://` feed is upgraded to `https://` and tried there. If the https address can't be reached securely (certificate or connection failure), the show is marked with the status **"Not available securely"**; other errors (such as 404, or a feed that doesn't parse) mark it as broken, as for any feed. There is no App Transport Security exception, for feeds or for episodes.
- Requests carry no cookies and no identifiers, and use a `Queuecumber/<version>` User-Agent.

### Private (paid) feeds

Services like Supporting Cast, Patreon and Supercast give each subscriber a private feed address, added by pasting it in (POD-2). Paid shows sold through Apple Podcasts can't be supported: Apple only delivers them in its own app.

- The address is a secret: its token sits in the path or query, or it carries a login (`https://user:pass@host/feed`). It is stored like any feed address and, with sync on, goes only to the user's private iCloud.
- Logs and error messages only ever show the host (`FeedURL.redacted`).
- A login is sent as an HTTP Basic `Authorization` header, never in the URL, and only to the feed's own host: a redirect to another host drops it, and a permanent move to another host isn't stored, because the login can't go with it.

## CarPlay

The app has the CarPlay audio entitlement. A `CPTemplateApplicationScene` (declared in the scene manifest; the phone's window stays SwiftUI's) shows a tab bar with **Up Next**, **Topics** (the phone's Topics list, each row naming its liked topic), **Latest** and **Library** (shows, then their episodes) as list templates, and the system **Now Playing** template with a playback-rate button, an Up Next button and two buttons of its own: **series** (opens the playing episode's series, to pick another episode) and **Skip This Episode** (on to the next one, logged as `dismissed` with source `carPlay`). The series' name there opens the series too (CarPlay makes only the album title a button, so while the car is connected Now Playing gives the series as the album instead of the artist); in Android Auto it is a link to the series' folder, in cars that support it. Rows in Latest and on a series' page say the series, then the episode's age, short ("Genstart · 3 t"). CarPlay allows no long press or context menus in lists, which is why these actions live on Now Playing. The phone's and the TV's players have the same **Go to Series** (on TV in the long-press menu): the series opens on top of the player, and picking an episode there brings the player back (one ending doesn't). On the phone, tapping the series' name does the same. Picking another episode from the series counts as `switched` for the one that was playing, which is neutral and keeps it in Up Next. It drives the same `AppModel` as the phone, so the queue, positions and history are shared, and the lists follow changes on the phone. Artwork in the lists is what's already on the device; the car never triggers a download. Test it with the Simulator's *I/O › External Displays › CarPlay*.

## Queue ranking

Plain, explainable rules; episode topics feed only the Topics list beside the queue (see "Episode topics"), not the queue itself. Each new or unplayed episode gets a score. The first version (POD-20) is kept as `QueueRanker.v1`, so changes can be measured against it (see "Measuring the ranking").

- **Show affinity:** the show's listening signals, decayed over about 60 days:

  | What you did | Counts |
  |---|---|
  | Heard to the end (the played rule above) | +1 |
  | Skipped in the player, less than halfway in | −1 |
  | Skipped in the player, halfway or more | 0 (you heard most of it; often just the outro) |
  | Chose another episode midway (`switched`) | 0, however far in: it stays in the queue, started |
  | "Skip This Episode", less than halfway in | −0.3 |
  | "Less From This Series" | −1 |
  | Moved up / down by hand | +0.5 / −0.5 |
  | Started one the queue didn't put first: further down Up Next, from Latest or a show's page | +0.5 |

  A skip or "Skip This Episode" of the exploration pick counts half: it was the ranking's idea, not yours. For the same reason, starting the exploration pick isn't counted as picking it over the queue (otherwise its +0.5 would cancel the half skip, and a show you keep skipping would never fade out of exploration).

  The good and the bad add up separately into a **share of good outcomes**, smoothed towards 50 % as if every show started with one good and one bad: 3 out of 3 finished gives about +0.6, 12 finished and 12 skipped gives 0, and a long good record approaches +1. v1 squashed the plain sum instead, so 20 finished out of 40 started counted more than 3 out of 3.
- **Exploration:** the 5th place goes to a show you haven't started an episode of in your last **10** plays, so the ranking doesn't only feed itself. Each such show draws a number from what its share of good outcomes could be (Thompson sampling): a show with little history has a wide spread and so a fair chance, a show you keep skipping fades out, and one you like comes back. The draw is seeded by the day, so the queue stays put within a day. Its newest episode takes the place. (v1 took the show heard longest ago.) If the top 5 already holds such a show, nothing changes. Pinned shows and episodes placed by hand still go first, and a pinned show doesn't count as something different. Its reason is "Something different: a show you haven't heard lately".
- **Freshness:** decays with the episode's age; news-like shows decay faster. What you do wins over how often a show comes out: once you've started 3 episodes of a show, the median time from release to your first start says what it is to you. Within **1.5 days** it's news (1-day half-life); after **21 days** or more it's back catalogue (60-day half-life, so its age hardly matters). Otherwise a show that publishes about daily counts as news.
- **Continuity:** episodes already started rank high; for serial shows, the next episode in order follows the last finished one.
- **Pins:** pinned shows always go first. Manual queue edits are kept and never reordered by the ranking.

The app can show the user why an episode is where it is ("You finish most episodes of this show").

Starting values, to be tuned with real listening:
- affinity half-life 60 days, squashed so it never outweighs a brand-new episode by much;
- freshness half-life 7 days, or 1 day for shows that publish about daily;
- a started episode gets +2, so it stays near the top;
- finished, skipped and removed episodes leave the queue; the queue holds at most 50 entries, plus anything placed by hand.

Taking an episode out by hand comes in two kinds:
- **Skip This Episode** (`dismissed`, the full swipe in Up Next) takes it out and counts a little against the show (−0.3, see above), so many of them add up. The episode stays unplayed in Latest and on the show's page.
- **Less From This Series** (`removedFromQueue`) takes it out and counts against the show, like skipping it half-heard in the player (`skipped`).

`QueueMaintainer` rebuilds the queue in one transaction; the app runs it after each refresh and after adding a show. Candidates are the newest **3** unplayed episodes of each subscribed show from the last **90 days**, plus anything started or placed by hand, so a show with a long back catalogue doesn't flood the queue.

Serial shows (`itunes:type` serial) aren't handled yet; that needs the parser to read the tag.

### Measuring the ranking

`QueueReplay` replays listening history: for every episode started (once, and not when the player moved on by itself), it rebuilds the queue as a ranking would have built it just before, from what was out and what had been heard by then, and records where the episode was. It reports how often it was first and in the top 5, the mean reciprocal rank, how often it wasn't queued at all, and how often the first entry was started and then skipped early. It can't know past pins or hand placements, so it leaves them out for every ranking alike.

To measure on real history, copy `library.sqlite` from a device (Xcode › Devices and Simulators › the app › Download Container, then `AppData/Library/Application Support/Queuecumber/library.sqlite`) and run

```sh
QUEUECUMBER_REPLAY_DB=/path/to/copy/library.sqlite swift test --package-path QueuecumberKit --filter replayRealHistory
```

It prints v1 against the current ranking. The copy is private listening history: keep it out of the repository. A change to the ranking should beat what it replaces here before it ships.

`QueueScenarioTests` checks the ranking without real listening: eight weeks of made-up shows on their own schedules and a listener who treats each show one way (finishes it, skips it early or only the outro, swipes it away, "Less From This Series", switches away and comes back, moves episodes by hand, sometimes picks from further down or the exploration slot). It checks every signal against the approved weights, that finished, skipped and removed episodes never come back, that a switched episode stays on top, the exploration rules at every rebuild, pins and hand placements, and that learning spares the listener at least half the episodes they don't want compared with a ranking that learns nothing. It runs with the other package tests in CI.

## Episode topics

Each episode gets up to 5 short topics, found on the device from text the feed already gave: the title, the cleaned show notes (the longer of `content:encoded` and the description, without HTML, links, and lines about sponsors, codes, "follow us" and the like) and the feed's `itunes:keywords` and `<category>`. No audio is downloaded or transcribed for it, and nothing is fetched: Podcasting 2.0 transcripts and chapters would mean an extra request to the show's host per episode, so they're left out.

- **Apple Intelligence** (Foundation Models, guided generation): up to 5 topics in the episode's own language. The model sees only the episode's own text (`TopicText.prompt`): shown the topics in use, it gave them to episodes they had nothing to do with. A topic already in use gets its known spelling afterwards. Used when `SystemLanguageModel.default.isAvailable` (Apple Intelligence on, and the device language supported; Danish from iOS 26.1).
- **Language analysis** (NaturalLanguage) everywhere else, including Apple TV, and when the model fails on an episode: names of people, places and organisations, nouns in both the title and the notes or three times in the notes, plus the feed's keywords. Where the framework doesn't know names (Danish), capitals in the notes show them (`TextNames`); without word classes a word has to recur more. After a failure the model gets one more try, a day later.
- **Kept** (`TopicNames.tidy`, whatever found them): not words that say nothing on their own (`TopicNames.stopwords`), the show's name, which part it is ("pt1", also at the end of a topic; `EpisodeParts`), or a word that is part of another topic; half a name becomes the whole one from the notes. These rules are the same on Android, and both apps test them against `shared-tests/topics/`.
- **When:** while the app is in front (at launch, when it comes to the front and after a refresh), and in the background while the device charges (`BackgroundTopics`, a `BGProcessingTask` that needs external power; iOS picks the time and may slow the model down or cut the run short). In batches of 40, at most 400 each time. Cancelled when the app goes to the background (the run stops after the episode it is on); a background refresh never tags. Queued episodes first, then episodes heard in the last 180 days (what learning and Your Topics read), then the newest 3 unplayed episodes of each current show from the last 90 days: the candidates for the lists (`QueueMaintainer`). Nothing reads the topics of the rest, and running the model on every episode kept devices busy and warm for a long time. For the same reason `TaggingPace` rests between episodes when the device gets warm, and waits when it's hot or in Low Power Mode; Profile says so, and it goes on by itself.
- **Stored** in `episodeTopics`, never synced: each device finds its own. Only the names of confirmed topics sync (see Your Topics below). An episode is tagged again when its text changes (`textHash`) or another tagger ran (`tagger`, e.g. `model-3`). Profile › Topics shows which is in use and how many episodes it has been through, and can start over. While Apple Intelligence (or Gemini Nano on Android) is being downloaded, it says that too (`TopicModel`). The log says why the model isn't used: category `topics` on iOS, `adb logcat -s Nano` on Android, with the status or error code.

### Topics and Suggestions

The Up Next tab has three lists. **Shows** is the queue, unchanged: downloads, autoplay, CarPlay and sync follow it, including its exploration slot. **Topics** and **Suggestions** are lists to pick from, rebuilt off the main thread a moment after the queue, history or topics change, and never stored (`QueueMaintainer.lists`, from the same candidates and history as the queue). Playing from them is logged with source `latest`, so it counts as picking the episode over the queue (+0.5 for the show).

- **Topics:** a topic's outcomes are counted like a show's (the same weights, faded the same way) over the episodes that have it, and smoothed the same way. It counts as liked when the outcomes lean good, add up to at least **1.5**, and come from at least **2 shows** (otherwise it's just a favourite show by another name). Each candidate scores by its best liked topic, plus a little for being new; at most 2 per show, 30 in all. Started episodes aren't in it (they're in Shows).
- **Suggestions:** the newest episode of each show not started in the last 10 plays, ordered by the exploration slot's draw (seeded by the day). 20 at most. A show never heard says "A show you haven't started yet", others "Last heard …".
- **Your Topics** (Profile tab): the topics of episodes you've started or finished, most recently heard first, with how many such episodes had each (`Library.heardTopics`, read from the listening history and `episodeTopics`, topics differing only in case are one). A topic is **confirmed** once two played episodes had it (`HeardTopic.isConfirmed`; the parts of one episode count as one): only those are on the Profile tab itself, the rest are under All Topics (not shown on Apple TV). Confirmed topics are also stored in `confirmedTopic` once tagging has been through every episode you've played (`TopicTagger.progress`, `Library.updateConfirmedTopics`), and with sync on their names, nothing else, go to the user's other devices. There they count as confirmed, and are known topics for the taggers, so a subject gets the same name everywhere. A version that didn't know them yet skipped them, so the update that adds them reads a group's files again and fetches iCloud's topics once. Tapping one lists your current shows' episodes with it as a topic or in the title (`Library.episodes(matchingTopic:)`, on the device), and offers a search for shows about it, sent to the chosen provider only on that tap. On Apple TV the same, with the TV's search.
- **Measuring:** `QueueReplay.runLists` takes every episode picked over the queue and checks whether the Topics and Suggestions lists, rebuilt just before, held it in their first 10. `TopicsOnLibraryTests` runs it on a copy of a real library (`QUEUECUMBER_REPLAY_DB`, as above), with stored topics or, for episodes without, language analysis, and prints how much text each feed carries.

## Downloads (POD-3 decisions)

- Background `URLSession` for downloads. Wi-Fi only maps to `allowsCellularAccess` / `allowsExpensiveNetworkAccess`.
  - **"Only on Wi-Fi"** (on by default): automatic downloads wait for Wi-Fi (no cellular, no Low Data Mode). With it off, or for downloads you start by hand, any connection is used. Changing it restarts waiting transfers under the new rule.
  - The app runs the rules on launch, after a refresh and whenever the queue changes, then lines the running transfers up with the records (`DownloadReconciler`): every queued record without a transfer is started (also ones left over when the app was closed), and every transfer whose record the rules removed is cancelled.
  - Background app refresh (`BGAppRefreshTask`, asked for about hourly; iOS decides when) checks the feeds and starts new downloads while the app isn't open.
  - Files live in Application Support, excluded from backups, and a downloaded episode plays from its file.
  - **Deleting a download by hand** keeps its record as *expired* (like the "keep for X days" rule), so it isn't downloaded straight back while it's still near the top of the queue. Downloading it again by hand starts over.
- **Settings** (playback and downloads) are stored on the device only, in `UserDefaults`, and are not synced. All of them are on the **Profile** tab, under Your Topics (there is no Settings.bundle: iCloud status and removal need the app).
- Auto-download (on by default) keeps the top **5** queue entries downloaded. Per-show `always` / `never` override this.
- **5 GB** cap. When full, fewer episodes are downloaded; nothing in the top 5 is deleted to make room.
- An auto-downloaded episode is removed **24 h after it stops being wanted**:
  - it has been played to the end;
  - it was skipped or removed from the queue;
  - it has been ranked below the top 5.
  
  If it climbs back into the top 5 within those 24 h, it stays.
- **Manual downloads and "Always download" shows** follow the same rules:
  - removed 24 h after they're played;
  - an unheard one is kept until played, unless **"Keep manual downloads for X days"** is switched on (off by default; X = 7 when switched on). Then it is removed X days after it was downloaded, heard or not. Its record stays as *expired*, so it isn't downloaded straight back while it's still in the top 5 or the show's newest N.
- **"Always download" shows also have a per-show maximum** (default 3 episodes). Only the newest N unheard episodes are kept; older ones are removed 24 h after dropping out of the newest N.
- **Unsubscribing** removes all of the show's downloads 24 h later, so an accidental unsubscribe can be undone.
- An episode you download again after playing it isn't removed until you play it again.
- **Failed downloads** are retried after 15 minutes, then 30, 60 and so on (at most a day apart), up to 5 times. After that the failure is shown, and you can retry by hand.

So every download has a cleanup path.

## Search (POD-11)

- Add Series has a search field. A search is sent when the user submits it, not while typing, to **one** provider, chosen on the Profile tab: **Podcast Index** (default, `search/byterm`) or **Apple** (iTunes Search API, podcasts only). Never both.
- Only the search words go out: an ephemeral session with no cookies or cache, the usual `Queuecumber/<version>` User-Agent, and for Apple no country or language. Podcast Index requests are signed with the app's key (`X-Auth-Key`, `X-Auth-Date`, `Authorization` = SHA-1 of key + secret + date), which is the same in every copy of the app.
- Results show title and author only, no artwork, so a search contacts nobody but the provider. Subscribing (the + on a row) adds the feed as if its address had been pasted.
- Tapping a result opens a sheet (`SearchResultView`) that fetches that feed once (`AppModel.previewFeed`, the same `FeedFetcher` rules) to show artwork, the channel description, episode count and newest episodes, with a Subscribe button. Nothing is stored until the user subscribes. This contacts the publisher (and its artwork host) only on that tap, as subscribing would; the privacy policy says so.
- **The key is not in the repository.** `Config/Search.xcconfig` leaves it empty and includes a git-ignored `Config/Secrets.xcconfig` for local builds. TestFlight writes it into the archived app's Info.plist from the `testflight` environment's secrets. Without a key, Podcast Index search is unavailable (the Profile tab says so) and Apple search still works; CI and UI tests use a stub.

## Network calls (for the privacy policy)

1. The feeds, episode files and artwork of the shows the user subscribes to, fetched directly from their hosts. Artwork may sit on a different host than the feed (often an image CDN). It is fetched like feeds: https only (http addresses are tried as https), no cookies, no cache, the same User-Agent, and never with the feed's login. An episode's own artwork is used when it has one, otherwise the show's.
2. Search queries to the chosen provider (POD-9, see Search).
3. The user's own iCloud private database, if sync is enabled.

Nothing else.

## Asking for a rating

iPhone and iPad ask for an App Store rating with Apple's own prompt (StoreKit's `requestReview`); tvOS has none. `ReviewPrompt` decides on the device, from the listening history: at least **5** different episodes finished on at least **3** different days within the last **30 days**, and at least **120 days** since it last asked (kept in `UserDefaults`, not synced). `ReviewRequest.swift` picks the moment: a few seconds after the app comes to the front, only when nothing is playing, no sheet is open, no error is showing and no car is connected. The App Store has the last word: it shows the prompt at most three times a year, never to someone who turned such prompts off, and never in TestFlight builds. The app isn't told whether it was shown or what was answered.

## Decided in review

1. **Cleartext:** `http://` feeds are tried over https, otherwise reported as broken. No ATS exception.
2. **Queue order across devices:** a per-device switch between a shared queue and a separate one (see Sync).
