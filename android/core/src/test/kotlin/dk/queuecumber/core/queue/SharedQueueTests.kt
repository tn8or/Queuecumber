// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.queue

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.bool
import dk.queuecumber.core.doubleOrNull
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/**
 * The shared Up Next cases (shared-tests/queue), which the Swift tests
 * check too: both apps must build the same queue and lists from the same
 * history. Run with SHARED_TESTS_WRITE=queue to fill in the expected results
 * from this implementation after adding a case; the Swift tests then have
 * to agree.
 */
class SharedQueueTests {
    private val write = System.getenv("SHARED_TESTS_WRITE") == "queue"

    private fun hoursBefore(now: Instant, hours: Double): Instant = now.minusMillis(Math.round(hours * 3_600_000))

    private fun candidates(item: JsonObject, now: Instant) = item.getValue("candidates").arr.map {
        val c = it.obj
        QueueCandidate(
            c.str("key")!!, c.str("show")!!,
            c["publishedHoursAgo"]!!.doubleOrNull()?.let { hours -> hoursBefore(now, hours) },
            hoursBefore(now, c["firstSeenHoursAgo"]!!.doubleOrNull()!!),
            position = c["position"]?.doubleOrNull() ?: 0.0,
            completed = c.bool("completed") ?: false,
        )
    }

    private fun history(item: JsonObject, now: Instant) = item.getValue("history").arr.map {
        val s = it.obj
        ListeningSignal(
            s.str("key")!!, s.str("show")!!, ListeningSignal.Kind.of(s.str("kind")!!)!!,
            hoursBefore(now, s["hoursAgo"]!!.doubleOrNull()!!),
            fractionHeard = s["heard"]?.doubleOrNull(),
            explored = s.bool("explored") ?: false,
            origin = when (s.str("origin")) {
                "automatic" -> ListeningSignal.Origin.Automatic
                "queueTop" -> ListeningSignal.Origin.QueueTop
                "chosen" -> ListeningSignal.Origin.Chosen
                else -> ListeningSignal.Origin.Unknown
            },
            publishedAt = s["publishedHoursAgo"]?.doubleOrNull()?.let { hours -> hoursBefore(now, hours) },
        )
    }

    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

    @Test fun ranksTheSharedCases() {
        val root = Shared.json("queue/ranking.json").obj
        val base = Instant.ofEpochSecond(root.getValue("now").jsonPrimitive.long)
        val cases = root.getValue("cases").arr.map { element ->
            val item = element.obj
            val now = base.plusSeconds(Math.round((item["laterHours"]?.doubleOrNull() ?: 0.0) * 3600))
            var ranker = if (item.str("ranker") == "v1") QueueRanker.v1 else QueueRanker()
            item["maxLength"]?.doubleOrNull()?.let { ranker = ranker.copy(maxLength = it.toInt()) }
            val queue = ranker.rank(
                candidates(item, base), history(item, base),
                manual = item["manual"]?.arr?.map { ManualPlacement(it.obj.str("key")!!, it.obj["position"]!!.doubleOrNull()!!.toInt()) }
                    .orEmpty(),
                pinnedShows = item["pinned"]?.arr?.map { it.jsonPrimitive.content }?.toSet().orEmpty(),
                now = now,
            )
            val actual = queue.map { "${it.episodeKey} ${it.reason.raw}" }
            if (!write) {
                val expected = item.getValue("expected").arr.map { it.jsonPrimitive.content }
                assertEquals(item.str("name"), expected, actual)
            }
            JsonObject(item + ("expected" to strings(actual)))
        }
        val lists = root.getValue("lists").arr.map { element ->
            val item = element.obj
            val topics = item.getValue("topics").obj.mapValues { (_, list) -> list.arr.map { it.jsonPrimitive.content } }
            val ranker = QueueRanker()
            val candidates = candidates(item, base)
            val history = history(item, base)
            val topicList = ranker.topicList(candidates, history, topics, base).map { "${it.episodeKey} ${it.topic}" }
            val suggestions = ranker.suggestionList(candidates, history, base).map { "${it.episodeKey} ${it.kind.name.replaceFirstChar(Char::lowercaseChar)}" }
            if (!write) {
                assertEquals(item.str("name"), item.getValue("expectedTopics").arr.map { it.jsonPrimitive.content }, topicList)
                assertEquals(item.str("name"), item.getValue("expectedSuggestions").arr.map { it.jsonPrimitive.content }, suggestions)
            }
            JsonObject(item + mapOf("expectedTopics" to strings(topicList), "expectedSuggestions" to strings(suggestions)))
        }
        if (write) {
            val out = JsonObject(root + mapOf("cases" to JsonArray(cases), "lists" to JsonArray(lists)))
            Shared.file("queue/ranking.json").writeText(pretty.encodeToString(JsonElement.serializer(), out) + "\n")
        }
    }

    @Test fun drawsTheSameRandomNumbers() {
        val root = Shared.json("queue/generator.json").obj
        val results = root.getValue("seeds").arr.map { element ->
            val item = element.obj
            val seed = item.str("seed")!!
            val bits = SeededGenerator(seed).let { generator -> (0 until 3).map { generator.next().toString() } }
            val unit = SeededGenerator(seed).nextUnit()
            val betas = item.getValue("beta").arr.map { pair ->
                val (alpha, beta) = pair.arr.map { it.doubleOrNull()!! }
                SeededGenerator(seed).nextBeta(alpha, beta)
            }
            if (!write) {
                assertEquals(seed, item.getValue("next").arr.map { it.jsonPrimitive.content }, bits)
                assertEquals(seed, item["unit"]!!.doubleOrNull()!!, unit, 0.0)
                item.getValue("betaExpected").arr.map { it.doubleOrNull()!! }.zip(betas).forEach { (expected, actual) ->
                    // The same numbers up to the last bits of log, cos and pow on each platform.
                    assertEquals(seed, expected, actual, 1e-12)
                }
            }
            JsonObject(
                item + mapOf(
                    "next" to strings(bits), "unit" to JsonPrimitive(unit),
                    "betaExpected" to JsonArray(betas.map(::JsonPrimitive)),
                ),
            )
        }
        if (write) {
            val out = JsonObject(root + ("seeds" to JsonArray(results)))
            Shared.file("queue/generator.json").writeText(pretty.encodeToString(JsonElement.serializer(), out) + "\n")
        }
    }

    private companion object {
        val pretty = Json { prettyPrint = true; prettyPrintIndent = " " }
    }
}
