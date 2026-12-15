# Shared test data

Test data that both apps check: the Swift package tests (`QueuecumberKit/Tests`, `SharedTests.swift`, `SharedSearchTests.swift`) and the Android `core` tests (`android/core/src/test`, `SharedFeedTests.kt`, `SharedSearchTests.kt`). Each file holds inputs and the results both implementations must give, so the iOS and Android apps derive the same keys, parse feeds alike, and so on. A rule changed on one side fails the other side's tests until it's changed there too.

- `feeds/urls.json`: feed address normalisation, podcast and episode keys, logins in addresses, secure redirects.
- `feeds/values.json`: `itunes:duration`, `pubDate`, HTML to plain text.
- `feeds/parse/`: feeds (`*.xml`) and what parsing them gives (`*.expected.json`; `{"error": …}` for a document that isn't a feed). Timestamps are seconds since 1970.
- `feeds/import.json`, `feeds/subscriptions.opml`: OPML and pasted-list import.
- `feeds/opml-export.json`: the exact OPML file written for a list of shows.
- `feeds/share-links.json`: which links the share button hands out.
- `search/`: Podcast Index and Apple search requests, and results read from responses.

All feeds and shows here are made up.
