// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.storage

import dk.queuecumber.core.feeds.Keys
import java.text.Collator
import java.time.Duration
import java.time.Instant
import java.util.Locale

// Episode topics (Library+Topics.swift): derived on this device from the
// feed's text, never synced.

/** Every episode you've played: Your Topics reads these. */
fun Library.playedEpisodeKeys(): Set<String> = database.read { db ->
    db.query(
        "SELECT DISTINCT episodeKey FROM listeningEvent WHERE kind IN ('started', 'finished') AND episodeKey IS NOT NULL",
    ) { it.text("episodeKey") }.toSet()
}

/**
 * Episodes worth tagging, most useful first: what's in Up Next, then
 * episodes heard lately (what learning and Your Topics read), then the
 * newest unplayed ones of each current show. Those are the candidates
 * for the lists, and nothing reads the topics of the rest: the model
 * costs too much battery to run it on every episode.
 */
fun Library.episodesToTag(
    now: Instant = Instant.now(),
    window: Duration = DEFAULT_QUEUE_WINDOW,
    perShow: Int = 3,
    historyWindow: Duration = Duration.ofDays(180),
): List<Episode> = database.read { db ->
    val queued = db.query(
        """
        SELECT episode.* FROM episode
        JOIN queueEntry ON queueEntry.episodeKey = episode.key
        ORDER BY queueEntry.position
        """,
        read = Episode::read,
    )
    val recent = db.query(
        """
        SELECT episode.* FROM episode
        JOIN podcast ON podcast.key = episode.podcastKey
        LEFT JOIN playState ON playState.episodeKey = episode.key
        WHERE podcast.unsubscribedAt IS NULL
          AND playState.completedAt IS NULL
          AND COALESCE(episode.publishedAt, episode.firstSeenAt) >= ?
        ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
        """,
        now.minus(window),
        read = Episode::read,
    )
    val heard = db.query(
        """
        SELECT episode.* FROM episode
        WHERE episode.key IN (SELECT episodeKey FROM listeningEvent WHERE at >= ?)
        ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
        """,
        now.minus(historyWindow),
        read = Episode::read,
    )
    val count = HashMap<String, Int>()
    val newest = recent.filter { count.merge(it.podcastKey, 1, Int::plus)!! <= perShow }
    (queued + heard + newest).distinctBy { it.key }
}

/** Stored topics, by episode key. */
fun Library.episodeTopics(keys: Collection<String>): Map<String, EpisodeTopics> =
    if (keys.isEmpty()) {
        emptyMap()
    } else {
        database.read { db ->
            fetchByKeys(db, "episodeTopics", "episodeKey", keys, EpisodeTopics::read).associateBy { it.episodeKey }
        }
    }

/** Every episode's stored topics, by episode key. */
fun Library.allEpisodeTopics(): Map<String, EpisodeTopics> = database.read { db ->
    db.query("SELECT * FROM episodeTopics", read = EpisodeTopics::read).associateBy { it.episodeKey }
}

/** Stores an episode's topics, unless the episode is gone. */
fun Library.saveTopics(topics: EpisodeTopics) = database.write { db ->
    if (Episode.fetch(db, topics.episodeKey) != null) topics.save(db)
}

/** Forgets every episode's topics, so they're all found again. */
fun Library.deleteAllTopics() = database.write { db -> db.execute("DELETE FROM episodeTopics") }

/** A topic of episodes you've played (see [heardTopics]). */
data class HeardTopic(
    /** As shown: the spelling of the most recently heard episode. */
    val topic: String,
    /** When you last played an episode with it; null when only another device knows it. */
    val lastHeard: Instant?,
    /** How many episodes you've played with it, as far as this device knows. */
    val episodeCount: Int,
    /** Confirmed on another of your devices, and synced from it. */
    val confirmedElsewhere: Boolean = false,
) {
    /**
     * True when it counts as confirmed: a subject you come back to rather
     * than something one episode mentioned. The only place this is decided.
     */
    val isConfirmed: Boolean get() = confirmedElsewhere || episodeCount >= CONFIRMING_EPISODES

    companion object {
        /** How many episodes you play with a topic before it is confirmed. */
        const val CONFIRMING_EPISODES = 2
    }
}

/**
 * The topics of episodes you've played, most recently heard first, then
 * those only your other devices know, for the Profile tab. Read from the
 * listening history and the topics found on this device, plus the
 * confirmed topics synced from the others. Topics that differ only in case
 * count as one, spelled as most recently heard. The parts of one episode
 * count as one episode ([EpisodeParts]).
 */
fun Library.heardTopics(limit: Int? = null): List<HeardTopic> = database.read { db ->
    val lastHeard = db.query(
        """
        SELECT episodeKey, MAX(at) AS lastAt FROM listeningEvent
        WHERE kind IN ('started', 'finished')
        GROUP BY episodeKey
        """,
    ) { it.text("episodeKey") to it.instant("lastAt") }.toMap()
    val records = fetchByKeys(db, "episodeTopics", "episodeKey", lastHeard.keys, EpisodeTopics::read)
    // Parts of one episode share a name here.
    val whole = HashMap<String, String>()
    db.query("SELECT key, podcastKey, title FROM episode") { Triple(it.text("key"), it.text("podcastKey"), it.text("title")) }
        .forEach { (key, show, title) -> if (key in lastHeard) whole[key] = show + "\n" + EpisodeParts.title(title) }
    val counted = HashMap<String, MutableSet<String>>()
    val byName = LinkedHashMap<String, HeardTopic>()
    // Newest first, so the first spelling met is the latest one.
    for (record in records.sortedByDescending { lastHeard.getValue(it.episodeKey) }) {
        val at = lastHeard.getValue(record.episodeKey)
        val seen = mutableSetOf<String>()
        for (topic in record.topics.map(EpisodeParts::withoutPart)) {
            val name = topicName(topic)
            if (name.isEmpty() || EpisodeParts.isMarker(name) || !seen.add(name)) continue
            if (!counted.getOrPut(name, ::HashSet).add(whole[record.episodeKey] ?: record.episodeKey)) continue
            val known = byName[name]
            byName[name] = known?.copy(episodeCount = known.episodeCount + 1) ?: HeardTopic(topic.trim(), at, 1)
        }
    }
    // Confirmed on another device: known here by name only.
    for (topic in db.query("SELECT * FROM confirmedTopic WHERE here = 0", read = ConfirmedTopic::read)) {
        val name = topicName(topic.name)
        if (name.isEmpty() || EpisodeParts.isMarker(name)) continue
        byName[name] = (byName[name] ?: HeardTopic(topic.name, null, 0)).copy(confirmedElsewhere = true)
    }
    val collator = Collator.getInstance()
    val sorted = byName.values.sortedWith(
        compareByDescending<HeardTopic> { it.lastHeard ?: Instant.MIN }
            .thenByDescending { it.episodeCount }
            .thenComparator { a, b -> collator.compare(a.topic, b.topic) },
    )
    if (limit != null) sorted.take(limit) else sorted
}

/** The names of confirmed topics, this device's and the others', newest first, for the taggers to use again. */
fun Library.confirmedTopicNames(): List<String> = database.read { db ->
    db.query("SELECT name FROM confirmedTopic ORDER BY confirmedAt DESC, id") { it.text("name") }
}

/**
 * Brings the stored confirmed topics, which sync, in line with this
 * device's history. Call it once every episode you've played has its topics: halfway
 * through finding them again, topics would seem to be gone. A topic only
 * another device confirmed is left alone.
 */
fun Library.updateConfirmedTopics(now: Instant = Instant.now()) {
    val confirmed = heardTopics().filter { it.episodeCount >= HeardTopic.CONFIRMING_EPISODES }
    val byId = LinkedHashMap<String, HeardTopic>()
    for (topic in confirmed) byId.putIfAbsent(Keys.topicId(topic.topic), topic)
    database.write { db ->
        val stored = HashSet<String>()
        for (row in ConfirmedTopic.fetchAll(db)) {
            stored.add(row.id)
            val isHere = row.id in byId
            if (row.here && !isHere) {
                db.execute("DELETE FROM confirmedTopic WHERE id = ?", row.id)
            } else if (row.here != isHere) {
                db.execute("UPDATE confirmedTopic SET here = ? WHERE id = ?", isHere, row.id)
            }
        }
        for ((id, topic) in byId) {
            if (id !in stored) ConfirmedTopic(id, topic.topic, topic.lastHeard ?: now, here = true).insert(db)
        }
    }
}

/**
 * Episodes of current shows with [topic] among their topics, or in their
 * title, newest first. Searches only what's on this device.
 */
fun Library.episodes(matchingTopic: String, limit: Int = 200): List<Episode> {
    val name = topicName(matchingTopic)
    if (name.isEmpty()) return emptyList()
    return database.read { db ->
        val tagged = db.query("SELECT * FROM episodeTopics", read = EpisodeTopics::read)
            .filter { record -> record.topics.any { topicName(it) == name } }
            .map { it.episodeKey }
            .toSet()
        // Titles are matched here rather than with SQL's LIKE, which folds
        // case only for ASCII: "Ørsted" must find "ørsted" too.
        db.query(
            """
            SELECT episode.* FROM episode
            JOIN podcast ON podcast.key = episode.podcastKey
            WHERE podcast.unsubscribedAt IS NULL
            ORDER BY COALESCE(episode.publishedAt, episode.firstSeenAt) DESC
            """,
            read = Episode::read,
        ).asSequence()
            .filter { it.key in tagged || it.title.contains(name, ignoreCase = true) }
            .take(limit)
            .toList()
    }
}

/** A topic as compared: trimmed and in lower case, so "AI" and "ai" are one. */
internal fun topicName(topic: String): String = topic.trim().lowercase(Locale.ROOT)
