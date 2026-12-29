// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.scale
import dk.queuecumber.app.R
import dk.queuecumber.app.QueuecumberApplication
import dk.queuecumber.core.UserAgent
import dk.queuecumber.core.downloads.DownloadRules
import dk.queuecumber.core.net.HttpRequest
import dk.queuecumber.core.net.UrlConnectionTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Show and episode artwork, as on iOS (ARCHITECTURE.md, "Artwork"): fetched
 * once over https (http is tried as https), with no cookies and the app's
 * User-Agent only, scaled to at most 1000 px and kept as JPEG in the cache
 * folder, which Android may clear. Decoded images stay in memory a while.
 */
class ArtworkStore(private val folder: File, appVersion: String) {
    private val transport = UrlConnectionTransport(timeoutMillis = 20_000, maxBytes = MAX_BYTES)
    private val headers = mapOf("User-Agent" to UserAgent.forVersion(appVersion))
    private val memory = object : LruCache<String, ImageBitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Addresses that failed this run, so a broken image isn't fetched for every row. */
    private val failed = ConcurrentHashMap.newKeySet<String>()

    fun cached(url: String): ImageBitmap? = memory.get(url)

    /**
     * A small JPEG of the image, only if it is already in the cache folder:
     * for the car and the notification, which never trigger a download.
     * Blocking.
     */
    fun cachedThumbnail(url: String, pixels: Int = THUMBNAIL_PIXELS): ByteArray? {
        val file = File(folder, fileName(url)).takeIf { it.exists() } ?: return null
        val bitmap = runCatching { decodeScaled(file.readBytes(), pixels) }.getOrNull() ?: return null
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /** The image, from memory, the cache folder or the network. Blocking: call it off the main thread. */
    fun load(url: String): ImageBitmap? {
        memory.get(url)?.let { return it }
        val file = File(folder, fileName(url))
        val bitmap = file.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
            ?: fetch(url)?.also { save(it, file) }
            ?: return null
        return bitmap.asImageBitmap().also { memory.put(url, it) }
    }

    private fun fetch(address: String): Bitmap? {
        if (address in failed) return null
        var url = DownloadRules.secureUrl(address)
        repeat(MAX_REDIRECTS) {
            val target = url ?: return failed(address)
            val response = runCatching { transport.send(HttpRequest(target, headers)) }.getOrNull()
                ?: return null // offline: try again next time
            when (response.status) {
                in 200..299 -> return decodeScaled(response.body) ?: failed(address)
                301, 302, 303, 307, 308 -> {
                    val next = response.header("location") ?: return failed(address)
                    url = runCatching { URI(target).resolve(next).toString() }.getOrNull()?.let(DownloadRules::secureUrl)
                }
                else -> return failed(address)
            }
        }
        return failed(address)
    }

    private fun failed(address: String): Bitmap? {
        failed += address
        return null
    }

    private fun save(bitmap: Bitmap, file: File) {
        runCatching {
            folder.mkdirs()
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            val part = File(folder, file.name + ".part")
            part.writeBytes(bytes)
            part.renameTo(file)
        }
    }

    companion object {
        const val MAX_PIXELS = 1000
        const val THUMBNAIL_PIXELS = 320
        private const val MAX_BYTES = 10 * 1024 * 1024
        private const val MAX_REDIRECTS = 5
        private val MEMORY_BYTES = (Runtime.getRuntime().maxMemory() / 16).toInt()

        fun fileName(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg"

        /** Decodes at most [maxPixels] on the longer side, sampling down first so a huge image never fills memory. */
        fun decodeScaled(data: ByteArray, maxPixels: Int = MAX_PIXELS): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            if (longest <= 0) return null
            var sample = 1
            while (longest / (sample * 2) >= maxPixels) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val side = maxOf(decoded.width, decoded.height)
            if (side <= maxPixels) return decoded
            val scale = maxPixels.toFloat() / side
            return decoded.scale((decoded.width * scale).toInt(), (decoded.height * scale).toInt())
        }
    }
}

/** A square of artwork with rounded corners; a placeholder until (or unless) the image is there. */
@Composable
fun Artwork(url: String?, size: Dp, modifier: Modifier = Modifier) {
    val store = (LocalContext.current.applicationContext as QueuecumberApplication).artwork
    // The state outlives a change of url: clear it at once (or take the cached image),
    // so the old cover never shows while the new one loads.
    val image by produceState(url?.let(store::cached), url) {
        value = url?.let(store::cached)
        if (url != null && value == null) value = withContext(Dispatchers.IO) { store.load(url) }
    }
    val shape = RoundedCornerShape(size / 8)
    Box(
        modifier = modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = image
        if (loaded != null) {
            Image(loaded, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                painterResource(R.drawable.ic_podcasts),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(size / 4).fillMaxSize(),
            )
        }
    }
}
