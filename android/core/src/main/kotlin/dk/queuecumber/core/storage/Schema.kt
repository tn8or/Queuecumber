// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

/**
 * The database schema: the same tables, columns and migration names as
 * QueuecumberKit's Storage/Schema.swift, so the two apps keep one data
 * model (see "Data model" in docs/ARCHITECTURE.md).
 * Never edit a registered migration; add a new one instead.
 */
internal object Schema {
    class Migration(val id: String, val statements: List<String>)

    val migrations = listOf(
        Migration(
            "v1",
            listOf(
                """
                CREATE TABLE podcast (
                    key TEXT PRIMARY KEY NOT NULL,
                    feedURL TEXT NOT NULL UNIQUE,
                    title TEXT NOT NULL,
                    author TEXT,
                    artworkURL TEXT,
                    podcastGUID TEXT,
                    etag TEXT,
                    lastModified TEXT,
                    lastRefreshAt DATETIME,
                    status TEXT NOT NULL DEFAULT 'ok',
                    upgradedFromHTTP BOOLEAN NOT NULL DEFAULT 0,
                    downloadPolicy TEXT NOT NULL DEFAULT 'followQueue',
                    alwaysMaxEpisodes INTEGER NOT NULL DEFAULT 3,
                    playbackSpeed DOUBLE NOT NULL DEFAULT 1.0,
                    subscribedAt DATETIME NOT NULL,
                    unsubscribedAt DATETIME
                )
                """,
                """
                CREATE TABLE episode (
                    key TEXT PRIMARY KEY NOT NULL,
                    podcastKey TEXT NOT NULL REFERENCES podcast(key) ON DELETE CASCADE,
                    guid TEXT NOT NULL,
                    title TEXT NOT NULL,
                    publishedAt DATETIME,
                    duration DOUBLE,
                    enclosureURL TEXT NOT NULL,
                    enclosureLength INTEGER,
                    mimeType TEXT,
                    isVideo BOOLEAN NOT NULL DEFAULT 0,
                    summary TEXT,
                    firstSeenAt DATETIME NOT NULL
                )
                """,
                "CREATE INDEX episode_on_podcastKey ON episode(podcastKey)",
                "CREATE INDEX episode_on_publishedAt ON episode(publishedAt)",
                // Keyed by episode key without a foreign key: synced play
                // state can arrive before this device has fetched the episode.
                """
                CREATE TABLE playState (
                    episodeKey TEXT PRIMARY KEY NOT NULL,
                    position DOUBLE NOT NULL DEFAULT 0,
                    completedAt DATETIME,
                    lastPlayedAt DATETIME
                )
                """,
                """
                CREATE TABLE listeningEvent (
                    id TEXT PRIMARY KEY NOT NULL,
                    episodeKey TEXT NOT NULL,
                    podcastKey TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    at DATETIME NOT NULL,
                    position DOUBLE
                )
                """,
                "CREATE INDEX listeningEvent_on_podcastKey ON listeningEvent(podcastKey)",
                "CREATE INDEX listeningEvent_on_at ON listeningEvent(at)",
                """
                CREATE TABLE queueEntry (
                    episodeKey TEXT PRIMARY KEY NOT NULL,
                    position INTEGER NOT NULL,
                    origin TEXT NOT NULL,
                    pinned BOOLEAN NOT NULL DEFAULT 0
                )
                """,
                """
                CREATE TABLE download (
                    episodeKey TEXT PRIMARY KEY NOT NULL,
                    state TEXT NOT NULL,
                    localFile TEXT,
                    bytes INTEGER,
                    origin TEXT NOT NULL,
                    finishedAt DATETIME,
                    unwantedSince DATETIME
                )
                """,
            ),
        ),
        Migration(
            "v2-download-attempts",
            listOf(
                "ALTER TABLE download ADD COLUMN requestedAt DATETIME",
                "ALTER TABLE download ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE download ADD COLUMN failedAt DATETIME",
            ),
        ),
        Migration(
            "v3-network-failures",
            listOf("ALTER TABLE podcast ADD COLUMN lastNetworkFailureAt DATETIME"),
        ),
        Migration(
            "v4-episode-artwork",
            listOf("ALTER TABLE episode ADD COLUMN artworkURL TEXT"),
        ),
        Migration("v5-sync", SyncSchema.statements),
        Migration(
            "v6-listening-context",
            listOf(
                "ALTER TABLE listeningEvent ADD COLUMN duration DOUBLE",
                "ALTER TABLE listeningEvent ADD COLUMN source TEXT",
                "ALTER TABLE listeningEvent ADD COLUMN queuePosition INTEGER",
                "ALTER TABLE listeningEvent ADD COLUMN queueReason TEXT",
                "ALTER TABLE listeningEvent ADD COLUMN speed DOUBLE",
                "ALTER TABLE listeningEvent ADD COLUMN route TEXT",
                "ALTER TABLE listeningEvent ADD COLUMN device TEXT",
                "ALTER TABLE listeningEvent ADD COLUMN timeZone TEXT",
                // Why the ranking placed an entry; device-local.
                "ALTER TABLE queueEntry ADD COLUMN reason TEXT",
            ),
        ),
        Migration(
            "v7-heard-and-skipped-forward",
            listOf(
                "ALTER TABLE listeningEvent ADD COLUMN heard DOUBLE",
                "ALTER TABLE listeningEvent ADD COLUMN skippedForward DOUBLE",
            ),
        ),
        Migration(
            "v8-episode-topics",
            listOf(
                "ALTER TABLE episode ADD COLUMN showNotes TEXT",
                "ALTER TABLE episode ADD COLUMN keywords TEXT NOT NULL DEFAULT '[]'",
                // Derived on each device; no sync trigger.
                """
                CREATE TABLE episodeTopics (
                    episodeKey TEXT PRIMARY KEY NOT NULL REFERENCES episode(key) ON DELETE CASCADE,
                    topics TEXT NOT NULL,
                    summary TEXT,
                    source TEXT NOT NULL,
                    tagger TEXT NOT NULL,
                    textHash TEXT NOT NULL,
                    taggedAt DATETIME NOT NULL
                )
                """,
            ),
        ),
        Migration(
            "v9-share-links",
            listOf(
                "ALTER TABLE podcast ADD COLUMN websiteURL TEXT",
                "ALTER TABLE episode ADD COLUMN link TEXT",
                // Filled by the next refresh of each feed: forget the
                // validators, so an unchanged feed is still read in full.
                "UPDATE podcast SET etag = NULL, lastModified = NULL",
            ),
        ),
        Migration(
            "v10-confirmed-topics",
            listOf(
                """
                CREATE TABLE confirmedTopic (
                    id TEXT PRIMARY KEY NOT NULL,
                    name TEXT NOT NULL,
                    confirmedAt DATETIME NOT NULL,
                    here BOOLEAN NOT NULL
                )
                """,
            ) + SyncSchema.confirmedTopicTriggers + listOf(
                // The version before this one skipped other devices' topics but
                // counted their files as read: read them again (an older
                // version of a record never wins).
                "DELETE FROM syncState WHERE key LIKE 'group.read.%'",
            ),
        ),
        Migration(
            "v11-synced-settings",
            listOf(
                "CREATE TABLE syncedSetting (id TEXT PRIMARY KEY NOT NULL, isOn BOOLEAN NOT NULL)",
                // As for confirmed topics: read again what the version before this one skipped.
                "DELETE FROM syncState WHERE key LIKE 'group.read.%'",
            ),
        ),
        Migration(
            "v12-forget-copied-topics",
            listOf(
                // The model was shown the topics in use and gave them to
                // episodes they had nothing to do with. Episodes no longer up
                // for tagging would keep those, so all of the model's are found again.
                "DELETE FROM episodeTopics WHERE tagger LIKE 'model-2%'",
            ),
        ),
    )

    /** Runs the migrations not yet applied, up to and including [upTo] when given. */
    fun migrate(database: Database, upTo: String? = null) = database.write { db ->
        db.execute("CREATE TABLE IF NOT EXISTS migrations (identifier TEXT PRIMARY KEY NOT NULL)")
        val done = db.query("SELECT identifier FROM migrations") { it.text(0) }.toSet()
        for (migration in migrations) {
            if (migration.id !in done) {
                migration.statements.forEach { db.execute(it.trimIndent()) }
                db.execute("INSERT INTO migrations (identifier) VALUES (?)", migration.id)
            }
            if (migration.id == upTo) break
        }
    }
}
