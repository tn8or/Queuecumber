// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

// The sending side of change tracking (from Library+Sync.swift). Applying
// changes from other devices comes with Google Drive sync (POD-41).

/** Records waiting to be sent, oldest change first. */
fun Library.pendingChanges(limit: Int = 400): List<SyncChange> = database.read { db ->
    db.query("SELECT * FROM syncChange ORDER BY seq LIMIT ?", limit) {
        SyncChange(enumOf(it.text("recordType")), it.text("recordID"), it.long("seq"), it.instant("changedAt"))
    }
}

/**
 * Forgets a change once it has been sent. A change made since [change] was
 * read has a higher seq and stays, so it's sent too.
 */
fun Library.markSent(change: SyncChange) = database.write { db ->
    db.execute(
        "DELETE FROM syncChange WHERE recordType = ? AND recordID = ? AND seq = ?",
        change.recordType, change.recordId, change.seq,
    )
}
