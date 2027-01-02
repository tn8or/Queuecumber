// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CarPlay
import MediaPlayer
import Testing
import UIKit
@testable import Queuecumber

@MainActor
struct CarPlayTabTests {
    @Test func tabsAppearInExpectedOrder() {
        #expect(CarPlayTab.allCases == [.upNext, .topics, .latest, .library])
    }

    /// CarPlay refuses a tab bar with more tabs than it allows.
    @Test func tabsFitTheCarsTabBar() {
        #expect(CarPlayTab.allCases.count <= CPTabBarTemplate.maximumTabCount)
    }

    @Test func everyTabHasAnIconAndAnEmptyText() {
        for tab in CarPlayTab.allCases {
            #expect(UIImage(systemName: tab.systemImage) != nil)
            #expect(!tab.title.isEmpty)
            #expect(!tab.emptyTitle.isEmpty)
        }
    }

    @Test func topicRowsNameTheSeriesAndTheTopic() {
        #expect(CarPlayTab.topicDetail(show: "Genstart", topic: "Ukraine") == "Genstart · Ukraine")
        #expect(CarPlayTab.topicDetail(show: "Genstart", topic: nil) == "Genstart")
        #expect(CarPlayTab.topicDetail(show: "Genstart", topic: "") == "Genstart")
    }

    private var english: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = Locale(identifier: "en_US")
        calendar.timeZone = TimeZone(identifier: "Europe/Copenhagen")!
        return calendar
    }

    /// Latest rows: series first, then the age, short.
    @Test func latestRowsNameTheSeriesThenTheAge() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let hours = CarPlayTab.ageDetail(show: "Genstart", publishedAt: now.addingTimeInterval(-3 * 3_600 - 120), now: now, calendar: english)
        #expect(hours == "Genstart · 3h")
        let days = CarPlayTab.ageDetail(show: "Genstart", publishedAt: now.addingTimeInterval(-2 * 86_400 - 60), now: now, calendar: english)
        #expect(days == "Genstart · 2d")
    }

    @Test func aFreshEpisodeReadsAsAMinute() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let detail = CarPlayTab.ageDetail(show: "Genstart", publishedAt: now.addingTimeInterval(-10), now: now, calendar: english)
        #expect(detail.hasPrefix("Genstart · 1"))
    }

    @Test func anUnknownOrFutureDateShowsOnlyTheSeries() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(CarPlayTab.ageDetail(show: "Genstart", publishedAt: nil, now: now, calendar: english) == "Genstart")
        #expect(CarPlayTab.ageDetail(show: "Genstart", publishedAt: now.addingTimeInterval(3_600), now: now, calendar: english) == "Genstart")
    }

    @Test func everyPlayerButtonHasAnIcon() {
        for button in CarPlayPlayerButton.allCases {
            #expect(UIImage(systemName: button.systemImage) != nil)
        }
        // Speed plus ours must fit the Now Playing screen's five buttons.
        #expect(CarPlayPlayerButton.allCases.count + 1 <= 5)
    }

    /// The series' name on the car's Now Playing screen can be tapped, and
    /// the app listens for it.
    @Test func theSeriesNameIsAButton() {
        let delegate = CarPlaySceneDelegate()
        delegate.configureNowPlaying()
        defer { CPNowPlayingTemplate.shared.remove(delegate) }
        #expect(CPNowPlayingTemplate.shared.isAlbumArtistButtonEnabled)
        #expect(delegate.responds(to: #selector(CPNowPlayingTemplateObserver.nowPlayingTemplateAlbumArtistButtonTapped(_:))))
    }

    /// CarPlay makes only the album title a button, and shows the artist
    /// too: in the car the series is the album, elsewhere the artist.
    @Test func theSeriesIsTheAlbumOnlyInTheCar() throws {
        let model = UITestSeed.makeModel()
        let episode = try #require(model.queue.first)
        model.play(episode.key, from: .upNext)
        defer { model.pause() }
        func shown(_ property: String) -> String? {
            MPNowPlayingInfoCenter.default().nowPlayingInfo?[property] as? String
        }
        #expect(shown(MPMediaItemPropertyArtist) == "Test Show")
        #expect(shown(MPMediaItemPropertyAlbumTitle) == nil)

        model.carPlayConnected = true
        #expect(shown(MPMediaItemPropertyAlbumTitle) == "Test Show")
        #expect(shown(MPMediaItemPropertyArtist) == nil)

        model.carPlayConnected = false
        #expect(shown(MPMediaItemPropertyArtist) == "Test Show")
        #expect(shown(MPMediaItemPropertyAlbumTitle) == nil)
    }
}
