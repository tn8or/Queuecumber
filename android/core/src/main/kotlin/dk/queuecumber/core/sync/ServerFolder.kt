// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.setSyncValue
import dk.queuecumber.core.storage.syncValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** The server answered with an error; [status] is its HTTP status. */
class SyncServerException(val status: Int, message: String) : IOException(message)

/**
 * A group's folder on the sync server (sync-server/ in this repository),
 * with plain HTTPS. It's shown the group's access token and sealed files,
 * nothing else: no account, no device name, not even the phone's model.
 *
 * Small files that are new since the last list come along with it, so a
 * sync is usually one request; [library] remembers how far that was. One
 * instance per sync.
 */
class ServerFolder(secret: SyncSecret, private val baseUrl: String, private val library: Library) : RemoteFolder {
    private val token = secret.accessToken
    private var contents = emptyMap<String, ByteArray>()

    override fun list(): List<String> {
        val after = library.syncValue(CURSOR)?.toString(Charsets.UTF_8) ?: "0"
        val body = Json.parseToJsonElement(call("GET", "?after=$after").toString(Charsets.UTF_8)).jsonObject
        val files = body.getValue("files").jsonArray.map { it.jsonObject }
        contents = files.mapNotNull { file ->
            file["data"]?.let { file.getValue("name").jsonPrimitive.content to Base64.getDecoder().decode(it.jsonPrimitive.content) }
        }.toMap()
        // A file that isn't read after all is asked for by name next time.
        library.setSyncValue(body.getValue("cursor").jsonPrimitive.content.toByteArray(Charsets.UTF_8), CURSOR)
        return files.map { it.getValue("name").jsonPrimitive.content }
    }

    override fun read(name: String): ByteArray = contents[name] ?: try {
        call("GET", "/$name")
    } catch (error: SyncServerException) {
        throw if (error.status == 404) RemoteFileMissingException(name) else error
    }

    override fun create(name: String, bytes: ByteArray) {
        call("PUT", "/$name", bytes)
    }

    override fun delete(name: String) {
        call("DELETE", "/$name")
    }

    override fun deleteEverything() {
        call("DELETE", "")
    }

    private fun call(method: String, path: String, body: ByteArray? = null): ByteArray =
        callSyncServer(method, "$baseUrl/v1/files$path", token, body)

    private companion object {
        const val CURSOR = "group.cursor"
    }
}

/** The sync server's pairings. It's shown neither the group's token nor the waiting device's key. */
class SyncServerPairings(private val baseUrl: String) : PairingServer {
    override fun leave(id: String, message: ByteArray) {
        callSyncServer("PUT", "$baseUrl/v1/pairings/$id", body = message)
    }
}

/** One request to the sync server. */
private fun callSyncServer(method: String, url: String, token: String? = null, body: ByteArray? = null): ByteArray {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 15_000
        readTimeout = 60_000
        // The token is for this server alone.
        instanceFollowRedirects = false
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
        // Android's own names the phone's model.
        setRequestProperty("User-Agent", "Queuecumber")
        if (body != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
            setFixedLengthStreamingMode(body.size)
        }
    }
    try {
        if (body != null) connection.outputStream.use { it.write(body) }
        when (val status = connection.responseCode) {
            in 200..299 -> return connection.inputStream.use { it.readBytes() }
            410 -> throw SyncRemovedException()
            507 -> throw SyncFullException()
            else -> throw SyncServerException(status, "The sync server answered $status for $method")
        }
    } finally {
        connection.disconnect()
    }
}
