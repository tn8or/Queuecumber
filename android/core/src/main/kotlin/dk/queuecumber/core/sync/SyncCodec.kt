// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.storage.AudioRoute
import dk.queuecumber.core.storage.DbEnum
import dk.queuecumber.core.storage.DeviceKind
import dk.queuecumber.core.storage.DownloadPolicy
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.ListeningSource
import dk.queuecumber.core.storage.PlayState
import dk.queuecumber.core.storage.QueueOrigin
import dk.queuecumber.core.storage.SyncPayload
import dk.queuecumber.core.storage.SyncedTopic
import dk.queuecumber.core.storage.SyncRecordType
import dk.queuecumber.core.storage.SyncedQueueEntry
import dk.queuecumber.core.storage.SyncedSetting
import dk.queuecumber.core.storage.SyncedShow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/** One record in a change file: its contents, or null when it was deleted. */
data class SyncRecord(
    val type: SyncRecordType,
    val id: String,
    val changedAt: Instant,
    val payload: SyncPayload?,
)

/**
 * Change files as JSON, before encryption. Field names follow the
 * database's columns; unknown fields are ignored, so a newer app can add some.
 */
object SyncCodec {
    const val VERSION = 1

    fun encode(records: List<SyncRecord>): ByteArray {
        val json = JsonObject(
            mapOf(
                "version" to JsonPrimitive(VERSION),
                "records" to JsonArray(records.map(::record)),
            ),
        )
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    /** @throws IllegalArgumentException for a file this app can't read. */
    fun decode(bytes: ByteArray): List<SyncRecord> {
        val root = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val version = root["version"]?.jsonPrimitive?.intOrNull
        require(version != null && version <= VERSION) { "Unknown change file version $version" }
        return root.getValue("records").jsonArray.mapNotNull { element ->
            // A record of a kind this app doesn't know is skipped, not fatal.
            runCatching { record(element.jsonObject) }.getOrNull()
        }
    }

    private fun record(record: SyncRecord): JsonObject {
        val fields = linkedMapOf<String, JsonElement>(
            "type" to JsonPrimitive(record.type.raw),
            "id" to JsonPrimitive(record.id),
            "changedAt" to JsonPrimitive(record.changedAt.toString()),
        )
        when (val payload = record.payload) {
            null -> fields["deleted"] = JsonPrimitive(true)
            is SyncPayload.Show -> fields["show"] = show(payload.show)
            is SyncPayload.Played -> fields["playState"] = playState(payload.state)
            is SyncPayload.Event -> fields["event"] = event(payload.event)
            is SyncPayload.Queue -> fields["queue"] = JsonArray(
                payload.entries.map {
                    obj("episodeKey" to it.episodeKey, "origin" to it.origin, "pinned" to it.pinned)
                },
            )
            is SyncPayload.Topic -> fields["topic"] = obj("name" to payload.topic.name)
            is SyncPayload.Setting -> fields["setting"] = obj("isOn" to payload.setting.isOn)
        }
        return JsonObject(fields)
    }

    private fun record(json: JsonObject): SyncRecord {
        val type = enumOf<SyncRecordType>(json.string("type")!!)
        val id = json.string("id")!!
        val changedAt = Instant.parse(json.string("changedAt")!!)
        val payload: SyncPayload? = if (json.bool("deleted") == true) null else when (type) {
            SyncRecordType.Podcast -> SyncPayload.Show(show(json.getValue("show").jsonObject))
            SyncRecordType.PlayState -> SyncPayload.Played(playState(json.getValue("playState").jsonObject))
            SyncRecordType.ListeningEvent -> SyncPayload.Event(event(json.getValue("event").jsonObject))
            SyncRecordType.SharedQueue -> SyncPayload.Queue(
                json.getValue("queue").jsonArray.map {
                    val entry = it.jsonObject
                    SyncedQueueEntry(
                        entry.string("episodeKey")!!,
                        entry.string("origin")?.let { raw -> enumOf<QueueOrigin>(raw) } ?: QueueOrigin.Auto,
                        entry.bool("pinned") ?: false,
                    )
                },
            )
            SyncRecordType.ConfirmedTopic -> SyncPayload.Topic(SyncedTopic(id, json.getValue("topic").jsonObject.string("name")!!))
            SyncRecordType.Setting -> SyncPayload.Setting(SyncedSetting(id, json.getValue("setting").jsonObject.bool("isOn")!!))
        }
        require(payload == null || payload.recordId == id) { "Record id doesn't match its contents" }
        return SyncRecord(type, id, changedAt, payload)
    }

    private fun show(show: SyncedShow) = obj(
        "key" to show.key, "feedURL" to show.feedUrl, "title" to show.title, "subscribedAt" to show.subscribedAt,
        "unsubscribedAt" to show.unsubscribedAt, "downloadPolicy" to show.downloadPolicy,
        "alwaysMaxEpisodes" to show.alwaysMaxEpisodes, "playbackSpeed" to show.playbackSpeed,
    )

    private fun show(json: JsonObject) = SyncedShow(
        key = json.string("key")!!,
        feedUrl = json.string("feedURL")!!,
        title = json.string("title") ?: "",
        subscribedAt = json.instant("subscribedAt")!!,
        unsubscribedAt = json.instant("unsubscribedAt"),
        downloadPolicy = json.string("downloadPolicy")?.let { enumOf<DownloadPolicy>(it) } ?: DownloadPolicy.FollowQueue,
        alwaysMaxEpisodes = json["alwaysMaxEpisodes"]?.jsonPrimitive?.intOrNull ?: 3,
        playbackSpeed = json.double("playbackSpeed") ?: 1.0,
    )

    private fun playState(state: PlayState) = obj(
        "episodeKey" to state.episodeKey, "position" to state.position,
        "completedAt" to state.completedAt, "lastPlayedAt" to state.lastPlayedAt,
    )

    private fun playState(json: JsonObject) = PlayState(
        episodeKey = json.string("episodeKey")!!,
        position = json.double("position") ?: 0.0,
        completedAt = json.instant("completedAt"),
        lastPlayedAt = json.instant("lastPlayedAt"),
    )

    private fun event(event: ListeningEvent) = obj(
        "id" to event.id, "episodeKey" to event.episodeKey, "podcastKey" to event.podcastKey, "kind" to event.kind,
        "at" to event.at, "position" to event.position, "duration" to event.duration, "source" to event.source,
        "queuePosition" to event.queuePosition, "queueReason" to event.queueReason, "speed" to event.speed,
        "route" to event.route, "device" to event.device, "timeZone" to event.timeZone, "heard" to event.heard,
        "skippedForward" to event.skippedForward,
    )

    private fun event(json: JsonObject) = ListeningEvent(
        id = json.string("id")!!,
        episodeKey = json.string("episodeKey")!!,
        podcastKey = json.string("podcastKey")!!,
        kind = enumOf<ListeningEventKind>(json.string("kind")!!),
        at = json.instant("at")!!,
        position = json.double("position"),
        duration = json.double("duration"),
        source = json.string("source")?.let { runCatching { enumOf<ListeningSource>(it) }.getOrNull() },
        queuePosition = json["queuePosition"]?.jsonPrimitive?.intOrNull,
        queueReason = json.string("queueReason"),
        speed = json.double("speed"),
        route = json.string("route")?.let { runCatching { enumOf<AudioRoute>(it) }.getOrNull() },
        device = json.string("device")?.let { runCatching { enumOf<DeviceKind>(it) }.getOrNull() },
        timeZone = json.string("timeZone"),
        heard = json.double("heard"),
        skippedForward = json.double("skippedForward"),
    )

    private fun obj(vararg fields: Pair<String, Any?>) = JsonObject(
        fields.filter { it.second != null }.associate { (name, value) ->
            name to when (value) {
                is String -> JsonPrimitive(value)
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                is Instant -> JsonPrimitive(value.toString())
                is DbEnum -> JsonPrimitive(value.raw)
                else -> error("Can't encode ${value!!::class}")
            }
        },
    )

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
    private fun JsonObject.double(name: String): Double? = (this[name] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.bool(name: String): Boolean? = (this[name] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.instant(name: String): Instant? = string(name)?.let(Instant::parse)

    private inline fun <reified T> enumOf(raw: String): T where T : Enum<T>, T : DbEnum =
        enumValues<T>().firstOrNull { it.raw == raw } ?: throw IllegalArgumentException("Unknown ${T::class.simpleName} $raw")
}
