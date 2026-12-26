// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.topics

import dk.queuecumber.core.feeds.Enclosure
import dk.queuecumber.core.feeds.FetchResult
import dk.queuecumber.core.feeds.ParsedEpisode
import dk.queuecumber.core.feeds.ParsedFeed
import dk.queuecumber.core.feeds.Validators
import dk.queuecumber.core.storage.Episode
import dk.queuecumber.core.storage.EpisodeTopics
import dk.queuecumber.core.storage.Library
import dk.queuecumber.core.storage.ListeningEvent
import dk.queuecumber.core.storage.ListeningEventKind
import dk.queuecumber.core.storage.SyncPayload
import dk.queuecumber.core.storage.record
import dk.queuecumber.core.storage.SyncedTopic
import dk.queuecumber.core.storage.allEpisodeTopics
import dk.queuecumber.core.storage.applyRemote
import dk.queuecumber.core.storage.episodeTopics
import dk.queuecumber.core.storage.saveTopics
import dk.queuecumber.core.storage.now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from QueuecumberKit/Tests/TopicsTests/TopicsTests.swift. */
class TopicTextTest {
    @Test fun cleanTakesOutHtmlLinksAndBoilerplate() {
        val html = """
            <p>We talk about the &quot;Mars&quot; mission &amp; NASA&#39;s plans.</p>
            <p>This episode is sponsored by Example. Use code PICKLE for 20% off.</p>
            <ul><li>Follow us on Instagram</li><li>https://example.com/show</li></ul>
            <p>00:12:30</p>
        """.trimIndent()
        assertEquals("We talk about the \"Mars\" mission & NASA's plans.", TopicText.clean(html))
    }

    @Test fun cleanHandlesDanish() {
        val html = "<p>Vi taler om sk&aelig;rgårdens &#248;er og &#xE6;bler.</p><p>Støt podcasten på Patreon</p>"
        assertEquals("Vi taler om skærgårdens øer og æbler.", TopicText.clean(html))
        assertEquals("&lt;", TopicText.decodeEntities("&amp;lt;"))
    }

    @Test fun usesTheLongerOfShowNotesAndDescription() {
        val episode = Episode(
            key = "e", podcastKey = "p", guid = "g", title = " Brine ", enclosureUrl = "https://example.com/e.mp3",
            summary = "<p>Short.</p>", firstSeenAt = now, showNotes = "<p>A much longer text about brine.</p>",
            keywords = listOf("dill"),
        )
        val text = TopicText.of(episode)
        assertEquals("Brine", text.title)
        assertEquals("A much longer text about brine.", text.body)
        assertEquals(listOf("dill"), text.keywords)
    }

    @Test fun hashFollowsTheText() {
        val a = TopicText("A", "Body")
        assertEquals(a.hash, TopicText("A", "Body").hash)
        assertNotEquals(a.hash, TopicText("A", "Body!").hash)
        assertNotEquals(a.hash, TopicText("A", "Body", listOf("k")).hash)
        // FNV-1a 64 of "A", unit separator, "Body", in hex as on iOS.
        assertEquals(16, a.hash.length)
    }
}

class TopicNamesTest {
    @Test fun tidyTrimsDropsRepeatsAndUsesKnownSpelling() {
        val tidy = TopicNames.tidy(listOf("#AI ", "ai", "", "Space travel.", "Football"), known = listOf("AI", "space travel"), limit = 2)
        assertEquals(listOf("AI", "space travel"), tidy)
    }
}

class WordTopicExtractorTest {
    @Test fun findsNamesAndRecurringWordsButNoFiller() {
        val text = TopicText(
            title = "NASA and the race to Mars",
            body = "In this episode we look at how NASA plans to send astronauts to Mars. " +
                "The rockets, the astronauts and the budget: why the rockets keep getting more expensive, " +
                "and what the astronauts will do on Mars.",
        )
        val found = WordTopicExtractor().topics(text, emptyList())
        val keys = found.topics.map { it.lowercase() }
        assertEquals(EpisodeTopics.Source.Language, found.source)
        assertTrue(found.topics.isNotEmpty() && found.topics.size <= 5)
        assertEquals(listOf("mars", "nasa"), keys.take(2))
        assertEquals("Mars", found.topics.first())
        // Three mentions aren't enough for a word that may not be a noun.
        assertFalse("astronauts" in keys)
        assertFalse("episode" in keys)
    }

    @Test fun looseWordsOfTheTitleAreNoTopics() {
        val text = TopicText(
            title = "Opening another heavy door",
            body = "A lighthouse keeper explains the lighthouse, and why every lighthouse needs a lighthouse keeper and paint.",
        )
        val keys = WordTopicExtractor().topics(text, emptyList()).topics.map { it.lowercase() }
        assertTrue("lighthouse" in keys)
        for (word in listOf("opening", "another", "heavy", "door", "paint")) assertFalse(word, word in keys)
    }

    @Test fun danishNamesAreWholeAndLooseWordsLeftOut() {
        val text = TopicText(
            title = "Endelig sommer med Holm",
            body = "I denne uge taler vi med Peter Holm om at bygge både. Bagefter fortæller Peter Holm om havet.",
        )
        val topics = WordTopicExtractor().topics(text, emptyList()).topics
        assertTrue(topics.toString(), "Peter Holm" in topics)
        val keys = topics.map { it.lowercase() }
        for (word in listOf("holm", "peter", "endelig", "denne", "fortæller")) assertFalse(word, word in keys)
    }

    @Test fun feedKeywordsCount() {
        val text = TopicText("Untitled", "", listOf("Fermentation", "Dill"))
        val found = WordTopicExtractor().topics(text, known = listOf("dill"))
        assertTrue("Fermentation" in found.topics)
        assertTrue("dill" in found.topics)
    }

    @Test fun capitalisedSentenceStartsAreNotNames() {
        val text = TopicText(
            title = "Gardening In Winter",
            body = "Today we prune. Tomatoes need light. Tomatoes need warmth. Tomatoes need water. Tomatoes grow.",
        )
        val topics = WordTopicExtractor().topics(text, emptyList()).topics
        // Not a name, but it recurs, in lower case like any word.
        assertEquals(listOf("tomatoes"), topics)
    }

    @Test fun danishNamesAndRecurringWords() {
        val text = TopicText(
            title = "Folketingsvalget i Aarhus",
            body = "Vi taler med borgmesteren i Aarhus om folketingsvalget. Hvordan påvirker folketingsvalget kommunen, " +
                "og hvad siger Mette Frederiksen?",
        )
        val keys = WordTopicExtractor().topics(text, emptyList()).topics.map { it.lowercase() }
        assertEquals("aarhus", keys.first())
        assertTrue("folketingsvalget" in keys)
        assertTrue("mette frederiksen" in keys)
        assertFalse("hvordan" in keys)
    }
}

/** Returns fixed topics, or fails, and counts its calls. */
private class FakeExtractor(override val name: String = "fake-1", val fails: Boolean = false) : TopicExtractor {
    var calls = 0
    val knownSeen = ArrayList<List<String>>()
    override fun topics(text: TopicText, known: List<String>): ExtractedTopics {
        calls++
        knownSeen.add(known.toList())
        if (fails) throw IllegalStateException("model busy")
        return ExtractedTopics(listOf("Topic of ${text.title}"), EpisodeTopics.Source.Model)
    }
}

/** Held back by the system. */
private class BusyExtractor : TopicExtractor {
    override val name = "fake-1"
    override fun topics(text: TopicText, known: List<String>): ExtractedTopics = throw TopicExtractorBusy()
}

private class FakeFallback : TopicExtractor {
    override val name = "fallback-1"
    override fun topics(text: TopicText, known: List<String>) = ExtractedTopics(listOf("fallback"), source = EpisodeTopics.Source.Language)
}

class TopicTaggerTest {
    private fun library(notes: String = "<p>Notes</p>", title: String = "Show"): Pair<Library, String> {
        val library = Library.inMemory()
        val show = library.subscribe("https://show.example.com/feed", now)
        library.apply(FetchResult.Updated(feed(notes, title), Validators(), null), show, now)
        return library to show
    }

    private fun feed(notes: String, title: String = "Show") = ParsedFeed(
        title = title, author = null, artworkUrl = null, podcastGuid = null,
        episodes = listOf(
            ParsedEpisode(
                guid = "one", title = "One", publishedAt = now.epochSecond - 86_400, duration = 600.0,
                enclosure = Enclosure("https://cdn.example.com/1.mp3", null, null), summary = null, showNotes = notes,
            ),
        ),
    )

    @Test fun waitsWhileThePhoneNeedsARest() {
        val (library, _) = library()
        val fake = FakeExtractor()
        assertEquals(0, TopicTagger(library, fake, pace = { TaggingPace.Waiting(TaggingPace.Reason.Warm) }).run(now = now))
        assertEquals(0, fake.calls)
        val rests = ArrayList<java.time.Duration>()
        assertEquals(1, TopicTagger(library, fake, pace = { TaggingPace.Eased }, sleep = { rests.add(it) }).run(now = now))
        // Nothing to rest after before the first episode.
        assertTrue(rests.isEmpty())
    }

    @Test fun aBusyExtractorIsNoFailure() {
        val (library, _) = library()
        assertEquals(0, TopicTagger(library, BusyExtractor(), FakeFallback()).run(now = now))
        assertTrue(library.allEpisodeTopics().isEmpty())
    }

    @Test fun tagsOnceAndAgainWhenTheTextChanges() {
        val (library, show) = library()
        val fake = FakeExtractor()
        val tagger = TopicTagger(library, fake)

        assertEquals(1, tagger.run(now = now))
        val key = library.episodes(show).first().key
        val stored = library.episodeTopics(listOf(key)).getValue(key)
        assertEquals(listOf("Topic of One"), stored.topics)
        assertEquals(null, stored.summary)
        assertEquals(EpisodeTopics.Source.Model, stored.source)
        assertEquals("fake-1", stored.tagger)

        assertEquals(0, tagger.run(now = now))
        assertEquals(1, fake.calls)

        // New show notes from the feed: tagged again.
        library.apply(FetchResult.Updated(feed("<p>Changed notes</p>"), Validators(), null), show, now)
        assertEquals(1, tagger.run(now = now))
        assertEquals(2, fake.calls)
    }

    @Test fun anotherExtractorTagsAgain() {
        val (library, _) = library()
        TopicTagger(library, FakeExtractor("fake-1")).run(now = now)
        assertEquals(1, TopicTagger(library, FakeExtractor("fake-2")).run(now = now))
    }

    @Test fun fallsBackWhenTheMainExtractorFails() {
        val (library, show) = library()
        val tagger = TopicTagger(library, FakeExtractor(fails = true), FakeFallback())
        assertEquals(1, tagger.run(now = now))
        val key = library.episodes(show).first().key
        val stored = library.episodeTopics(listOf(key)).getValue(key)
        assertEquals(EpisodeTopics.Source.Language, stored.source)
        // Not on every run, but the main extractor gets one more try a day later.
        assertEquals(0, tagger.run(now = now))
        val later = now.plus(TopicTagger.RETRY_AFTER)
        assertEquals(1, tagger.run(now = later))
        assertEquals("fake-1", library.episodeTopics(listOf(key)).getValue(key).tagger)
        assertEquals(0, tagger.run(now = later.plus(TopicTagger.RETRY_AFTER)))
    }

    @Test fun theSecondTryUsesTheMainExtractorAgain() {
        val (library, show) = library()
        TopicTagger(library, FakeExtractor(fails = true), FakeFallback()).run(now = now)
        val later = now.plus(TopicTagger.RETRY_AFTER)
        assertEquals(1, TopicTagger(library, FakeExtractor()).run(now = later))
        val key = library.episodes(show).first().key
        assertEquals(EpisodeTopics.Source.Model, library.episodeTopics(listOf(key)).getValue(key).source)
    }

    @Test fun stoppedHalfwayStoresNothing() {
        val (library, _) = library()
        var stopped = false
        // Fails as the app leaves the front, as a cancelled model call does.
        val extractor = object : TopicExtractor {
            override val name = "fake-1"
            override fun topics(text: TopicText, known: List<String>): ExtractedTopics {
                stopped = true
                throw IllegalStateException("cancelled")
            }
        }
        assertEquals(0, TopicTagger(library, extractor, FakeFallback()).run(now = now, cancelled = { stopped }))
        assertTrue(library.allEpisodeTopics().isEmpty())
    }

    @Test fun knownTopicsComeOnlyFromThisExtractor() {
        val (library, show) = library()
        val key = library.episodes(show).first().key
        library.saveTopics(
            EpisodeTopics(key, listOf("Noise"), source = EpisodeTopics.Source.Language, tagger = "old-1", textHash = "h", taggedAt = now),
        )
        val fake = FakeExtractor()
        TopicTagger(library, fake).run(now = now)
        assertEquals(listOf(emptyList<String>()), fake.knownSeen)
    }

    @Test fun knownTopicsAreConfirmedOnesByUseThenTheRest() {
        val known = TopicTagger.knownTopics(
            confirmed = listOf("From elsewhere", "Rare", "COMMON", "Older from elsewhere"),
            common = listOf("Common", "Once", "rare", "Twice"),
        )
        assertEquals(listOf("COMMON", "Rare", "From elsewhere", "Older from elsewhere", "Once", "Twice"), known)
    }

    @Test fun otherDevicesTopicsAreKnown() {
        val (library, show) = library()
        library.applyRemote(SyncPayload.Topic(SyncedTopic("t", "TOPIC of one")), now)
        val known = object : TopicExtractor {
            override val name = "fake-1"
            override fun topics(text: TopicText, known: List<String>) = ExtractedTopics(known, source = EpisodeTopics.Source.Model)
        }
        TopicTagger(library, known).run(now = now)
        val key = library.episodes(show).first().key
        assertEquals(listOf("TOPIC of one"), library.episodeTopics(listOf(key)).getValue(key).topics)
    }

    @Test fun progressCountsWhatThisTaggerHasDone() {
        val (library, show) = library()
        val episodes = library.episodes(show)
        val old = episodes.last()
        library.record(ListeningEvent(episodeKey = old.key, podcastKey = show, kind = ListeningEventKind.Started, at = now))
        library.saveTopics(
            EpisodeTopics(old.key, listOf("noise"), source = EpisodeTopics.Source.Language, tagger = "older-1", textHash = TopicText.of(old).hash, taggedAt = now),
        )
        val tagger = TopicTagger(library, FakeExtractor())
        assertEquals(TopicProgress(0, episodes.size, playedAreTagged = false), tagger.progress(now))
        // What was played comes first, so it's done before the rest.
        tagger.run(limit = 1, now = now)
        assertEquals(TopicProgress(1, episodes.size, playedAreTagged = true), tagger.progress(now))
        tagger.run(now = now)
        assertEquals(episodes.size, tagger.progress(now).tagged)
    }

    @Test fun theShowsNameIsNoTopic() {
        val (library, show) = library(
            "<p>Pickle Talk talks about Brine. Pickle Talk and Brine again, Pickle Talk.</p>",
            title = "Pickle Talk",
        )
        TopicTagger(library, WordTopicExtractor()).run(now = now)
        val key = library.episodes(show).first().key
        val topics = library.episodeTopics(listOf(key)).getValue(key).topics
        assertFalse("Pickle Talk" in topics)
        assertTrue("Brine" in topics)
    }

    @Test fun commonTopicsMostUsedFirst() {
        val records = listOf(listOf("Salt", "Brine"), listOf("salt"), listOf("Dill")).mapIndexed { i, topics ->
            EpisodeTopics("e$i", topics, source = EpisodeTopics.Source.Language, tagger = "t", textHash = "h", taggedAt = now)
        }
        assertEquals(listOf("Salt", "Brine", "Dill"), TopicTagger.commonTopics(records))
    }
}

class ModelTopicPromptTest {
    @Test fun thePromptHasTheKnownTopicsTitleAndNotes() {
        val prompt = ModelTopicPrompt.prompt(TopicText("Brine", "x".repeat(3_000), listOf("dill")), known = listOf("Salt"))
        assertTrue("Known topics: Salt" in prompt)
        assertTrue("Title: Brine" in prompt)
        assertTrue("Feed keywords: dill" in prompt)
        assertTrue(prompt.endsWith("x".repeat(ModelTopicPrompt.MAX_BODY_LENGTH) + "\n"))
    }

    @Test fun theTaggerNameHasTheModelSoAnUpdateTagsAgain() {
        assertEquals("model-2", ModelTopicPrompt.name(null))
        assertEquals("model-2", ModelTopicPrompt.name(" "))
        assertEquals("model-2/gemini-nano-v3.1", ModelTopicPrompt.name("gemini-nano-v3.1"))
        assertEquals("model-2/Nano-4-2026", ModelTopicPrompt.name("Nano 4 (2026)"))
        assertNotEquals(ModelTopicPrompt.name("nano-v3"), ModelTopicPrompt.name("nano-v4"))
    }

    @Test fun readsTheJsonEvenWithTextAround() {
        val answer = "Sure! ```json\n{\"topics\": [\"#Mars \", \"nasa\", \"Rockets\"]}\n```"
        val found = ModelTopicPrompt.read(answer, known = listOf("NASA"))
        assertEquals(listOf("Mars", "NASA", "Rockets"), found.topics)
        assertEquals(EpisodeTopics.Source.Model, found.source)
    }

    @Test fun anAnswerWithoutTopicsIsAFailure() {
        for (answer in listOf("I can't help with that.", "{\"topics\": []}", "{\"summary\": \"x\"}", "{broken")) {
            try {
                ModelTopicPrompt.read(answer, emptyList())
                org.junit.Assert.fail("Expected $answer to fail")
            } catch (_: Exception) {
            }
        }
    }
}
