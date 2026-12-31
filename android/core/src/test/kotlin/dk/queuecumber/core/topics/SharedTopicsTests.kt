// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.Shared
import dk.queuecumber.core.arr
import dk.queuecumber.core.feeds.Keys
import dk.queuecumber.core.obj
import dk.queuecumber.core.str
import dk.queuecumber.core.strOrNull
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The shared topic rules (shared-tests/topics), which the iOS tests check
 * too (SharedTopicsTests.swift): which topics are kept, how names are
 * read, and the words that are never topics.
 */
class SharedTopicsTests {
    private fun JsonElement.strings(): List<String> = arr.map { it.strOrNull()!! }

    @Test fun tidy() {
        for (case in Shared.json("topics/tidy.json").arr.map { it.obj }) {
            val result = TopicNames.tidy(
                case.getValue("topics").strings(),
                case.getValue("known").strings(),
                case.str("limit")!!.toDouble().toInt(),
                TextNames(case.str("body")!!, case.getValue("people").strings()),
                case.str("show")!!,
            )
            assertEquals(case.str("name"), case.getValue("expected").strings(), result)
        }
    }

    @Test fun names() {
        for (case in Shared.json("topics/names.json").arr.map { it.obj }) {
            val names = TextNames(case.str("body")!!, case.getValue("people").strings())
            for (word in case.getValue("words").arr.map { it.obj }) {
                val label = "${case.str("name")}: ${word.str("word")}"
                assertEquals(label, word.str("fullName"), names.fullName(word.str("word")!!))
                assertEquals(label, word.str("spelling"), names.spelling(word.str("word")!!))
            }
        }
    }

    @Test fun prompt() {
        for (case in Shared.json("topics/prompt.json").arr.map { it.obj }) {
            val text = TopicText(case.str("title")!!, case.str("body")!!, case.getValue("keywords").strings())
            assertEquals(case.str("name"), case.str("expected"), ModelTopicPrompt.episode(text))
        }
    }

    /** When Profile says the phone's own model is on its way. */
    @Test fun model() {
        for (case in Shared.json("topics/model.json").arr.map { it.obj }) {
            val model = TopicModel.entries.single { it.name.equals(case.str("model"), ignoreCase = true) }
            val says = model.saysOnItsWay(foundWithModel = case.str("foundWithModel").toBoolean())
            assertEquals(case.str("name"), case.str("saysOnItsWay").toBoolean(), says)
        }
    }

    @Test fun ids() {
        for (case in Shared.json("topics/ids.json").arr.map { it.obj }) {
            assertEquals(case.str("topic"), case.str("id"), Keys.topicId(case.str("topic")!!))
        }
    }

    @Test fun stopwords() {
        assertEquals(Shared.json("topics/stopwords.json").strings().toSet(), TopicNames.stopwords)
    }
}
