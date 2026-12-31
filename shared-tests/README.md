# Shared test data

Test data that both apps check: the Swift package tests (`QueuecumberKit/Tests`, `SharedTests.swift`, `SharedSearchTests.swift`, `SharedQueueTests.swift`) and the Android `core` tests (`android/core/src/test`, `SharedFeedTests.kt`, `SharedSearchTests.kt`, `SharedQueueTests.kt`). Each file holds inputs and the results both implementations must give, so the iOS and Android apps derive the same keys, parse feeds alike, and so on. A rule changed on one side fails the other side's tests until it's changed there too.

- `feeds/urls.json`: feed address normalisation, podcast and episode keys, logins in addresses, secure redirects.
- `feeds/values.json`: `itunes:duration`, `pubDate`, HTML to plain text.
- `feeds/parse/`: feeds (`*.xml`) and what parsing them gives (`*.expected.json`; `{"error": …}` for a document that isn't a feed). Timestamps are seconds since 1970.
- `feeds/import.json`, `feeds/subscriptions.opml`: OPML and pasted-list import.
- `feeds/opml-export.json`: the exact OPML file written for a list of shows.
- `feeds/share-links.json`: which links the share button hands out.
- `search/`: Podcast Index and Apple search requests, and results read from responses.
- `sync/keys.json`: the keys, codes and a sealed file that come from a sync group's secret (`sync-server/README.md`, on `main`, describes them). `SyncSecretTest` on Android, `SharedSyncTests` on iOS.
- `sync/changes.json`: a change file with every kind of record. `SyncCodecTest` on Android, `SharedSyncTests` on iOS.
- `topics/model.json`: when Profile says the device's own model (Apple Intelligence, Gemini Nano) is on its way. `SharedTopicsTests` on both sides.
- `refresh/problem.json`: when the "couldn't refresh" message appears, stays and goes away. `RefreshEndTests` on iOS, `RefreshEndTest` on Android.
- `voice/requests.json`: what a voice request asks for (Up Next, one of the series, or neither) and which episode of a series plays. `VoiceRequestTests` on iOS, `VoiceRequestTest` on Android.
- `queue/ranking.json`: Up Next cases (candidates, listening history, hand-placed entries, pinned shows) and the queue each must give, entry by entry with its reason, plus the Topics and Suggestions lists. Times are hours before `now`. `SharedQueueTests` on both sides.
- `queue/generator.json`: the seeded random numbers behind the exploration slot, which must be the same bits on both platforms.

To add a queue case, add its inputs and run the Android tests with `SHARED_TESTS_WRITE=queue ./gradlew --no-configuration-cache :core:test` to fill in the expected results; the Swift tests then have to agree.

All feeds and shows here are made up.
