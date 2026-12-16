// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** Access tokens for the user's Drive, from Google's sign-in on Android. Blocking. */
interface AccessTokens {
    /** A token for the drive.appdata scope. @throws DriveAuthException when the user must sign in again. */
    fun token(): String

    /** Drive turned [token] down: forget it, so [token] gets a fresh one. */
    fun refresh(stale: String)
}

/** Drive no longer accepts the app's access: the user must sign in again. */
class DriveAuthException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Drive answered with an error; [status] is its HTTP status. */
class DriveException(val status: Int, message: String) : IOException(message)

/**
 * The hidden app folder in the user's own Google Drive (appDataFolder),
 * through Drive's REST API (v3) with plain HTTPS: no Google client library.
 * Only the app can see the folder; the user can delete it from Drive's
 * settings. The app asks for the drive.appdata scope alone, so it can't
 * see anything else in the user's Drive.
 */
class DriveAppFolder(
    private val tokens: AccessTokens,
    private val baseUrl: String = "https://www.googleapis.com",
) : RemoteFolder {
    override fun list(): List<RemoteFile> {
        val files = mutableListOf<RemoteFile>()
        var page: String? = null
        do {
            val query = "spaces=appDataFolder&pageSize=1000&fields=" + encode("nextPageToken,files(id,name)") +
                (page?.let { "&pageToken=" + encode(it) } ?: "")
            val body = Json.parseToJsonElement(call("GET", "/drive/v3/files?$query").toString(Charsets.UTF_8)).jsonObject
            body["files"]?.jsonArray?.forEach { file ->
                val obj = file.jsonObject
                files += RemoteFile(obj.getValue("id").jsonPrimitive.content, obj.getValue("name").jsonPrimitive.content)
            }
            page = (body["nextPageToken"] as? JsonPrimitive)?.content
        } while (page != null)
        return files
    }

    override fun read(file: RemoteFile): ByteArray = call("GET", "/drive/v3/files/${encode(file.id)}?alt=media")

    override fun create(name: String, bytes: ByteArray): RemoteFile {
        val boundary = "qc" + UUID.randomUUID().toString().replace("-", "")
        val metadata = JsonObject(mapOf("name" to JsonPrimitive(name), "parents" to JsonArray(listOf(JsonPrimitive("appDataFolder")))))
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n".toByteArray(Charsets.UTF_8))
            write("--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(bytes)
            write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val answer = call(
            "POST", "/upload/drive/v3/files?uploadType=multipart&fields=" + encode("id,name"),
            body, "multipart/related; boundary=$boundary",
        )
        val obj = Json.parseToJsonElement(answer.toString(Charsets.UTF_8)).jsonObject
        return RemoteFile(obj.getValue("id").jsonPrimitive.content, obj.getValue("name").jsonPrimitive.content)
    }

    override fun delete(file: RemoteFile) {
        try {
            call("DELETE", "/drive/v3/files/${encode(file.id)}")
        } catch (error: DriveException) {
            // Already gone: another device compacted or removed it.
            if (error.status != 404) throw error
        }
    }

    /** One request, tried again once with a fresh token if Drive turned the token down. */
    private fun call(method: String, path: String, body: ByteArray? = null, contentType: String? = null): ByteArray {
        var token = tokens.token()
        repeat(2) { attempt ->
            val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", contentType)
                    setFixedLengthStreamingMode(body.size)
                }
            }
            try {
                if (body != null) connection.outputStream.use { it.write(body) }
                val status = connection.responseCode
                if (status in 200..299) return connection.inputStream.use { it.readBytes() }
                val error = connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                if (status == 401) {
                    if (attempt == 0) {
                        tokens.refresh(token)
                        token = tokens.token()
                        return@repeat
                    }
                    throw DriveAuthException("Drive turned the access down")
                }
                throw DriveException(status, "Drive answered $status for $method: ${reason(error)}")
            } finally {
                connection.disconnect()
            }
        }
        throw DriveAuthException("Drive turned the access down")
    }

    /** Drive's own reason, without the rest of its error body. */
    private fun reason(body: String): String = runCatching {
        Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
    }.getOrNull() ?: "no reason given"

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
