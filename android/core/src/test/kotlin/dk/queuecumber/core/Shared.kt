// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals

/** The test data the iOS and Android tests share (shared-tests/ at the repository root). */
object Shared {
    val dir: File = File(System.getProperty("sharedTests") ?: "../../shared-tests")

    fun file(path: String): File = File(dir, path).also { require(it.isFile) { "missing shared test file $it" } }
    fun bytes(path: String): ByteArray = file(path).readBytes()
    fun json(path: String): JsonElement = Json.parseToJsonElement(file(path).readText())
}

val JsonElement.obj: JsonObject get() = jsonObject
val JsonElement.arr: JsonArray get() = jsonArray
fun JsonObject.str(name: String): String? = (this[name] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
fun JsonObject.bool(name: String): Boolean? = (this[name] as? JsonPrimitive)?.booleanOrNull
fun JsonElement.strOrNull(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
fun JsonElement.doubleOrNull(): Double? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull

/** JSON equality where 3723 and 3723.0 are the same number, as on the iOS side. */
fun assertJsonEquals(expected: JsonElement, actual: JsonElement, message: String = "") {
    assertEquals(message, canonical(expected), canonical(actual))
}

private fun canonical(e: JsonElement): Any? = when (e) {
    JsonNull -> null
    is JsonObject -> e.mapValues { canonical(it.value) }.toSortedMap()
    is JsonArray -> e.map { canonical(it) }
    is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.doubleOrNull ?: e.content
}
