// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The App Store screenshots, from the made-up library (`-ScreenshotSeed`).
/// Runs only from the Screenshots workflow (screenshots.yml), which sets
/// SCREENSHOTS=1 and saves the full-size images it attaches.
/// SCREENSHOT_LANGUAGE=da makes the Danish set.
final class ScreenshotTests: XCTestCase {
    private var app: XCUIApplication!

    private static var danish: Bool {
        ProcessInfo.processInfo.environment["SCREENSHOT_LANGUAGE"] == "da"
    }

    /// Labels the test finds things by, in the language being shot.
    private func label(_ english: String) -> String {
        guard Self.danish else { return english }
        return [
            "Up Next": "Næste",
            "Latest": "Nyeste",
            "Library": "Bibliotek",
            "Add Series": "Tilføj serier",
            "Topics": "Emner",
        ][english] ?? english
    }

    override func setUpWithError() throws {
        try XCTSkipUnless(
            ProcessInfo.processInfo.environment["SCREENSHOTS"] == "1",
            "App Store screenshots are made by the Screenshots workflow."
        )
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = Self.danish
            ? ["-ScreenshotSeed", "-AppleLanguages", "(da)", "-AppleLocale", "da_DK"]
            : ["-ScreenshotSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
    }

    /// The whole screen, status bar included, at full resolution.
    private func shoot(_ name: String) {
        sleep(1) // Let animations settle.
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = "AppStore-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private var firstEpisode: XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'episode-'")).firstMatch
    }

    func testAppStoreScreenshots() {
        // 1. Up Next, ranked from the made-up listening.
        XCTAssertTrue(firstEpisode.waitForExistence(timeout: 30))
        shoot("01-up-next")

        // 2. Topics found on the device from the episodes' keywords.
        let modes = app.segmentedControls["up-next-mode"]
        if modes.waitForExistence(timeout: 30) {
            modes.buttons[label("Topics")].tap()
            sleep(4) // Tagging runs in the background as the app opens.
            shoot("02-topics")
            modes.buttons.element(boundBy: 0).tap()
            XCTAssertTrue(firstEpisode.waitForExistence(timeout: 30))
        }

        // 3. The player, partway into an episode, paused.
        firstEpisode.tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        XCTAssertTrue(miniInfo.waitForExistence(timeout: 30))
        miniInfo.tap()
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))
        let scrubber = app.sliders["nowPlaying.scrubber"]
        if scrubber.waitForExistence(timeout: 30) {
            scrubber.adjust(toNormalizedSliderPosition: 0.37)
        }
        sleep(2) // The seek pauses, loads, then plays on.
        let playPause = app.buttons["nowPlaying.playPause"]
        if playPause.exists { playPause.tap() }
        shoot("03-now-playing")
        app.buttons["nowPlaying.close"].tap()

        // 4. Latest episodes from every show.
        app.tab(label("Latest")).tap()
        sleep(1)
        shoot("04-latest")

        // 5. Library, then one show.
        app.tab(label("Library")).tap()
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'show-'")).firstMatch
            .waitForExistence(timeout: 30))
        shoot("05-library")
        // With 16 series the list is longer than the screen: scroll to the one about privacy.
        let show = app.buttons[Self.danish ? "show-Den stille motor" : "show-The Quiet Engine"]
        for _ in 0..<6 where !show.isHittable { app.swipeUp() }
        XCTAssertTrue(show.isHittable)
        show.tap()
        sleep(1)
        shoot("06-series")
        app.backButton().tap()

        // 6. Searching for a show.
        app.tab(label("Up Next")).tap()
        let addShow = app.buttons[label("Add Series")].firstMatch
        XCTAssertTrue(addShow.waitForExistence(timeout: 30))
        addShow.tap()
        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 30))
        field.tap()
        field.typeText(Self.danish ? "have\n" : "gardening\n")
        XCTAssertTrue(app.staticTexts[Self.danish ? "Haven efter mørke" : "Gardening After Dark"].waitForExistence(timeout: 30))
        shoot("07-search")

        // 7. Settings: sync and search provider. A fresh start, rather than
        // finding the sheet's close button while the search field is active.
        app.terminate()
        app.launch()
        app.tab(label("Library")).tap()
        app.buttons["library.settings"].tap()
        XCTAssertTrue(app.buttons["settings.done"].waitForExistence(timeout: 30))
        _ = app.scrolledTo(app.descendants(matching: .any)["settings.searchProvider"])
        shoot("08-settings")
    }
}
