# Queuecumber for Android

The Android app: native Kotlin and Jetpack Compose. It follows the same rules as the iOS app; read [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md) first.

- `core`: everything that isn't UI, in plain Kotlin (the counterpart of `QueuecumberKit`). Tested on the JVM, no emulator needed. `core/topics` finds episode topics like iOS's Topics module (POD-40): `TopicText` cleans the show notes the same way, and `TopicTagger` tags while the app is in front, never in the background. Android has no word-class tagger like NaturalLanguage, so `WordTopicExtractor` (names, title words, recurring words, feed keywords) stands in for `LanguageTopicExtractor`; Where the phone has Gemini Nano, `app/topics/NanoTopicExtractor` asks it through ML Kit's Prompt API (`ModelTopicPrompt`: iOS's instructions, a JSON answer), with word analysis as the fallback. ML Kit logs its use through Google's data transport library; the manifest removes that library's upload backend, so nothing is sent, and `NoUsageLoggingTest` fails if a dependency brings one back.
- `core/storage`: the database, with the same tables, columns, migrations and sync triggers as the iOS app's `Storage` (GRDB there; Google's `androidx.sqlite` driver with SQLite built in here, so every Android version runs the same SQLite). Dates are stored as GRDB stores them, UTC text with milliseconds.
- `core/sync`: optional sync through the user's own Google Drive app folder (POD-41), on the iCloud sync's model: shows, play states, the history and the shared queue, the later change wins per record. Drive has no sync engine, so `DriveSync` appends change files per device, reads the others' in order, and replaces its own old files with one full copy now and then. Each record keeps its version (`syncRecord`), so files read out of order never undo a later change. Everything is encrypted on the device with AES-256-GCM (`SyncCrypto`) before it goes to Drive. A marker file (`k-<id>.qcsync`, sealed with the key) names the folder's data: a phone joining checks its key against it, and a phone whose marker is gone stops, because the data was removed. `DriveAppFolder` talks to Drive's REST API with plain HTTPS (no Google client library), asking only for the `drive.appdata` scope. Up Next is shared only when that setting is on, as on iOS. `SyncKeyCode` writes the key as a code to type on another phone.
- `core/queue`: Up Next: the ranking, the Topics and Suggestions lists, the replay that measures a ranking against history, and `QueueMaintainer`, which rebuilds the stored queue. The same rules and numbers as `QueuecumberKit`'s `Queue`, held together by `shared-tests/queue`.
- `core/playback`: `PlaybackController`, the iOS controller ported with its tests: where you are, what you finished or skipped, speed per show, sleep timer, restoring the last episode. It drives a `PlayerEngine`.
- `core/downloads` and `core/refresh`: the download rules (`DownloadPlanner`, `DownloadCoordinator`, `DownloadReconciler`) and the feed refresh (`FeedRefresher`, `RefreshSchedule`), ported from iOS with their tests, plus `EpisodeDownloader`, which fetches an episode over https only.
- `app`: the Android app (package `dk.queuecumber.app`, Android 10 / API 29 and later). `app/playback` has the engine on Media3's ExoPlayer and `PlaybackService`, the media session that keeps playing in the background and takes the notification's, headphones' and Bluetooth buttons; they go through the controller, so they are recorded like a tap in the app. The service is a `MediaLibraryService`, so Android Auto can browse it (POD-39): `CarLibrary` gives Up Next, Topics, Latest and Library (shows, then their episodes) like CarPlay's tabs, and an episode picked in the car is played through the controller as played from the car. Car artwork is only what is already cached, sent as small images in the items: the car never starts a download. "Play Queuecumber" by voice plays Up Next. `app/background` runs refresh and downloads through WorkManager: an hourly refresh while there is a network, a download sync after every refresh and queue change, and one foreground worker per episode (unmetered networks only for automatic downloads while "Wi-Fi only" is on). Downloads live in the no-backup folder.
- `app/ui`: the screens in Compose (POD-38): Up Next with its Series, Topics and Suggestions lists, Latest, Library with each show's page, Add Series (search Podcast Index or Apple, paste addresses, import OPML), Profile with your topics, the settings and OPML export (kept on the device in `app/settings`, not synced), the mini player and Now Playing (video plays in it). `AppModel` reads the library off the main thread and drives the controller; artwork is fetched like on iOS (https only, scaled to 1000 px, JPEG in the cache folder) by `ArtworkStore`, with no image library. Icons are Google's Material Symbols (Apache 2.0) as vector drawables.

Build and test (JDK 21, Android SDK with platform 37.1):

```sh
cd android
./gradlew test lint assembleDebug       # JVM tests, lint, debug APK
./gradlew connectedDebugAndroidTest     # instrumented tests on a running emulator or device
```

Both apps check the same test data in [shared-tests/](../shared-tests/README.md), so they follow the same rules (keys, feed parsing, import, search).

CI (`.github/workflows/android.yml`) runs both on GitHub's Linux runners, the instrumented tests on emulators with the oldest and newest supported Android.

`core` runs on the JVM in tests, so Android lint never sees it: `:core:test` first runs Animal Sniffer against Android 10's API (minSdk 29), which fails the build on a Java call older Androids don't have.

The Podcast Index API key comes from the environment or a Gradle property (`PODCASTINDEX_API_KEY`, `PODCASTINDEX_API_SECRET`) into `BuildConfig`, never from the repository; without it, search uses Apple Podcasts.

Dependency versions are locked: `gradle.lockfile` per module, `buildscript-gradle.lockfile` (plugins) and `settings-gradle.lockfile`. After changing a dependency, run `./gradlew lockDependencies --write-locks` and commit the lock files.

Dependencies: AndroidX/Jetpack only (Google's own libraries), and only ones that send nothing anywhere. No analytics, crash reporting or other SDKs.

## Trying the app

Every CI run of the Android workflow keeps the debug app as an artifact (Actions, the run, Artifacts: `queuecumber-android-debug-<commit>`, a zip with `app-debug.apk`), for 14 days. Drag the APK onto a running emulator in Android Studio, or `adb install -r app-debug.apk`. Use an emulator image with Google Play for Gemini Nano, Drive sync and Block Store. It is signed with `app/debug.keystore`, the same key everywhere, so a newer one installs over an older one. It has no Podcast Index key (artifacts of a public repository can be downloaded by anyone), so search uses Apple Podcasts.

## Google Drive sync (POD-41)

`app/drive` gets a `drive.appdata` access token from Google's Identity authorization client and keeps the sync key in Block Store, which backs it up end-to-end encrypted and brings it to a new phone restored from the old one; a phone set up without that gets the key by typing the code from Profile on the other phone. `DriveSyncWorker` syncs when the app comes to the front or leaves it, shortly after changes and pauses, and with the hourly refresh.

The app holds no OAuth client id: Google matches the app by its package name and signing certificate. So, once, in a Google Cloud project of your own:

1. Enable the Google Drive API.
2. Set up the OAuth consent screen (external, app name Queuecumber, the privacy page) with the scope `.../auth/drive.appdata`. It is a non-sensitive scope, so Google needs no verification.
3. Create OAuth client ids of type Android for `dk.queuecumber.app` with the SHA-1 of the upload key and of Play's app signing key (Play Console, App integrity).
4. For debug builds, repeat 1-3 in a second, separate Google Cloud project, with one Android client for the debug key (`app/debug.keystore`, SHA-1 `2F:59:E9:33:8F:C0:30:93:45:21:0E:C8:25:C6:CC:F8:A7:3B:0E:58`). That key is public, so anyone can sign an app with it. It must never sit in the project with the release keys: Drive's app folder belongs to the project, so an app signed with it could delete or change the real sync folder (it still can't read it without the sync key). The debug project's folder is a separate one, used only for testing.

Until then, turning sync on fails with "Couldn't turn on Drive sync"; the tests stand in for Google (`FakeDriveConnection`).

## Releasing (POD-42)

- Icon: `design/android-icon.py` makes the adaptive icon (and the one-colour themed icon) from `design/icon.svg` as vector drawables. Change the SVG and run it again rather than editing the drawables.
- Backup: the library and the settings go into Android's backup and phone transfers, downloads and caches never; cloud backup only where it's encrypted on the device. A restored library gets a new sync identity (`forgetSyncIdentity`), so two phones never write under one id.
- `android-release.yml` (started by hand) tests, lints and builds the release bundle, signed with the upload key from the `play` environment, numbered 100 + run number like TestFlight builds, and keeps it as a run artifact for the Play Console. CI builds the minified release bundle on every change too, so R8 problems show up early.
