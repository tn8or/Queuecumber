// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CarPlay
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
}
