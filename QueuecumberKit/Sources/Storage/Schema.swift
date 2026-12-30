// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import GRDB

/// Database schema, as laid out in docs/ARCHITECTURE.md ("Data model").
/// Never edit a registered migration; add a new one instead.
enum Schema {
    static var migrator: DatabaseMigrator {
        var migrator = DatabaseMigrator()

        migrator.registerMigration("v1") { db in
            try db.create(table: "podcast") { t in
                t.primaryKey("key", .text)
                t.column("feedURL", .text).notNull().unique()
                t.column("title", .text).notNull()
                t.column("author", .text)
                t.column("artworkURL", .text)
                t.column("podcastGUID", .text)
                t.column("etag", .text)
                t.column("lastModified", .text)
                t.column("lastRefreshAt", .datetime)
                t.column("status", .text).notNull().defaults(to: FeedStatus.ok.rawValue)
                t.column("upgradedFromHTTP", .boolean).notNull().defaults(to: false)
                t.column("downloadPolicy", .text).notNull().defaults(to: DownloadPolicy.followQueue.rawValue)
                t.column("alwaysMaxEpisodes", .integer).notNull().defaults(to: 3)
                t.column("playbackSpeed", .double).notNull().defaults(to: 1.0)
                t.column("subscribedAt", .datetime).notNull()
                t.column("unsubscribedAt", .datetime)
            }

            try db.create(table: "episode") { t in
                t.primaryKey("key", .text)
                t.column("podcastKey", .text).notNull().indexed()
                    .references("podcast", onDelete: .cascade)
                t.column("guid", .text).notNull()
                t.column("title", .text).notNull()
                t.column("publishedAt", .datetime).indexed()
                t.column("duration", .double)
                t.column("enclosureURL", .text).notNull()
                t.column("enclosureLength", .integer)
                t.column("mimeType", .text)
                t.column("isVideo", .boolean).notNull().defaults(to: false)
                t.column("summary", .text)
                t.column("firstSeenAt", .datetime).notNull()
            }

            // Keyed by episode key without a foreign key: synced play state can
            // arrive before this device has fetched the episode.
            try db.create(table: "playState") { t in
                t.primaryKey("episodeKey", .text)
                t.column("position", .double).notNull().defaults(to: 0)
                t.column("completedAt", .datetime)
                t.column("lastPlayedAt", .datetime)
            }

            try db.create(table: "listeningEvent") { t in
                t.primaryKey("id", .text)
                t.column("episodeKey", .text).notNull()
                t.column("podcastKey", .text).notNull().indexed()
                t.column("kind", .text).notNull()
                t.column("at", .datetime).notNull().indexed()
                t.column("position", .double)
            }

            try db.create(table: "queueEntry") { t in
                t.primaryKey("episodeKey", .text)
                t.column("position", .integer).notNull()
                t.column("origin", .text).notNull()
                t.column("pinned", .boolean).notNull().defaults(to: false)
            }

            try db.create(table: "download") { t in
                t.primaryKey("episodeKey", .text)
                t.column("state", .text).notNull()
                t.column("localFile", .text)
                t.column("bytes", .integer)
                t.column("origin", .text).notNull()
                t.column("finishedAt", .datetime)
                // When it stopped being wanted; drives the 24 h cleanup.
                t.column("unwantedSince", .datetime)
            }
        }

        migrator.registerMigration("v2-download-attempts") { db in
            try db.alter(table: "download") { t in
                // When the download was asked for, so an episode played
                // before it was downloaded again isn't removed straight away.
                t.add(column: "requestedAt", .datetime)
                // Failed attempts so far and when the last one failed, so
                // retries back off.
                t.add(column: "attempts", .integer).notNull().defaults(to: 0)
                t.add(column: "failedAt", .datetime)
            }
        }

        migrator.registerMigration("v3-network-failures") { db in
            try db.alter(table: "podcast") { t in
                // Lets a show whose host can't be reached wait a little
                // before the next try, without counting as refreshed.
                t.add(column: "lastNetworkFailureAt", .datetime)
            }
        }

        migrator.registerMigration("v4-episode-artwork") { db in
            try db.alter(table: "episode") { t in
                t.add(column: "artworkURL", .text)
            }
        }

        migrator.registerMigration("v5-sync") { db in
            try SyncSchema.create(db)
        }

        migrator.registerMigration("v6-listening-context") { db in
            // Context for later on-device learning; all optional, so older
            // events and events from older app versions stay valid.
            try db.alter(table: "listeningEvent") { t in
                t.add(column: "duration", .double)
                t.add(column: "source", .text)
                t.add(column: "queuePosition", .integer)
                t.add(column: "queueReason", .text)
                t.add(column: "speed", .double)
                t.add(column: "route", .text)
                t.add(column: "device", .text)
                t.add(column: "timeZone", .text)
            }
            // Why the ranking placed an entry; device-local.
            try db.alter(table: "queueEntry") { t in
                t.add(column: "reason", .text)
            }
        }

        migrator.registerMigration("v7-heard-and-skipped-forward") { db in
            try db.alter(table: "listeningEvent") { t in
                t.add(column: "heard", .double)
                t.add(column: "skippedForward", .double)
            }
        }

        migrator.registerMigration("v8-episode-topics") { db in
            try db.alter(table: "episode") { t in
                t.add(column: "showNotes", .text)
                t.add(column: "keywords", .text).notNull().defaults(to: "[]")
            }
            // Derived on each device; no sync trigger.
            try db.create(table: "episodeTopics") { t in
                t.primaryKey("episodeKey", .text)
                    .references("episode", onDelete: .cascade)
                t.column("topics", .text).notNull()
                t.column("summary", .text)
                t.column("source", .text).notNull()
                t.column("tagger", .text).notNull()
                t.column("textHash", .text).notNull()
                t.column("taggedAt", .datetime).notNull()
            }
        }

        migrator.registerMigration("v9-share-links") { db in
            try db.alter(table: "podcast") { t in
                t.add(column: "websiteURL", .text)
            }
            try db.alter(table: "episode") { t in
                t.add(column: "link", .text)
            }
            // Filled by the next refresh of each feed: forget the
            // validators, so a feed that hasn't changed is still read
            // in full instead of answering "not modified".
            try db.execute(sql: "UPDATE podcast SET etag = NULL, lastModified = NULL")
        }

        migrator.registerMigration("v10-confirmed-topics") { db in
            try db.create(table: "confirmedTopic") { t in
                // Keys.topicID, the same on every device.
                t.primaryKey("id", .text)
                t.column("name", .text).notNull()
                t.column("confirmedAt", .datetime).notNull()
                // Whether this device's own history confirms it; device-local.
                t.column("here", .boolean).notNull()
            }
            try SyncSchema.createConfirmedTopicTriggers(db)
            // The version before this one skipped other devices' topics but
            // counted them as read. A group's files are read again (older
            // versions of a record never win); iCloud's are fetched
            // once more (CloudSync).
            try db.execute(sql: "DELETE FROM syncState WHERE key LIKE 'group.read.%'")
            try db.execute(sql: """
                INSERT INTO syncState (key, value)
                SELECT '\(Library.missedRecordsKey)', X'01' WHERE EXISTS (SELECT 1 FROM syncState WHERE key = 'engineState')
                """)
        }

        migrator.registerMigration("v11-synced-settings") { db in
            try db.create(table: SyncedSetting.databaseTableName) { t in
                t.primaryKey("id", .text)
                t.column("isOn", .boolean).notNull()
            }
            // As for confirmed topics: read again what the version before
            // this one skipped.
            try db.execute(sql: "DELETE FROM syncState WHERE key LIKE 'group.read.%'")
            try db.execute(sql: """
                INSERT OR IGNORE INTO syncState (key, value)
                SELECT '\(Library.missedRecordsKey)', X'01' WHERE EXISTS (SELECT 1 FROM syncState WHERE key = 'engineState')
                """)
        }

        // The model was shown the topics in use and gave them to episodes
        // they had nothing to do with. Episodes no longer up for tagging
        // would keep those, so all of the model's are found again.
        migrator.registerMigration("v12-forget-copied-topics") { db in
            try db.execute(sql: "DELETE FROM episodeTopics WHERE tagger LIKE 'model-2%'")
        }

        return migrator
    }
}
