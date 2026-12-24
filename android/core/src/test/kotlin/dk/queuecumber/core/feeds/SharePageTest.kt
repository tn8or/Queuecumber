// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.core.feeds

import dk.queuecumber.core.feeds.ShareLinks.Shared
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The share page link (ShareLinksTests.swift, SharePageTests). */
class SharePageTest {
    @Test fun seriesRoundTripsThroughTheFragment() {
        val shared = Shared(feed = "https://feeds.example.com/show?format=rss", title = "Adfærd & co + #1")
        val link = ShareLinks.page(shared)!!
        assertTrue(link, link.startsWith("https://queuecumber.dk/share/#f="))
        assertTrue("nothing for the server to see", !link.substringBefore('#').contains('?'))
        assertEquals(shared, ShareLinks.shared(link))
    }

    @Test fun episodeRoundTrips() {
        val shared = Shared(
            feed = "https://feeds.example.com/show.rss", title = "Pickled",
            episodeTitle = "Brine: part 2", episodeLink = "https://example.com/ep?id=7",
        )
        assertEquals(shared, ShareLinks.shared(ShareLinks.page(shared)!!))
    }

    @Test fun readsTheLinksTheIPhoneMakes() {
        // URLComponents leaves : and / as they are in a fragment.
        val shared = ShareLinks.shared("https://queuecumber.dk/share/#f=https://feeds.example.com/show.rss&t=Pickled%20Brine&e=Part%202%2B3")
        assertEquals(Shared("https://feeds.example.com/show.rss", "Pickled Brine", "Part 2+3"), shared)
    }

    @Test fun privateFeedHasNoSharePage() {
        assertNull(ShareLinks.page(Shared(feed = "https://me:pw@example.com/feed", title = "Paid")))
        assertNull(ShareLinks.page(Shared(feed = "https://www.patreon.com/rss/x", title = "Paid")))
    }

    @Test fun trackingIsTakenOffTheEpisodeLink() {
        val shared = Shared(
            feed = "https://feeds.example.com/show.rss", title = "Pickled",
            episodeTitle = "Brine", episodeLink = "https://example.com/ep?utm_source=rss",
        )
        assertEquals("https://example.com/ep", ShareLinks.shared(ShareLinks.page(shared)!!)?.episodeLink)
    }

    @Test fun ignoresOtherLinks() {
        for (address in listOf(
            "https://queuecumber.dk/share/",
            "https://queuecumber.dk/share/#t=No%20feed",
            "https://queuecumber.dk/share/#f=javascript:alert(1)&t=x",
            "https://example.com/share/#f=https://feeds.example.com/a&t=x",
            "https://queuecumber.dk/guide.html#f=https://feeds.example.com/a&t=x",
            "http://queuecumber.dk/share/#f=https://feeds.example.com/a&t=x",
        )) {
            assertNull(address, ShareLinks.shared(address))
        }
    }
}
