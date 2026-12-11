// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The Apple TV App Store screenshots, from the made-up library
/// (`-ScreenshotSeed`). Runs only from the Screenshots workflow, which sets
/// SCREENSHOTS=1 (and SCREENSHOT_LANGUAGE=da for the Danish set).
final class TVScreenshotTests: XCTestCase {
    private var app: XCUIApplication!
    private var remote: XCUIRemote { XCUIRemote.shared }

    private static var danish: Bool {
        ProcessInfo.processInfo.environment["SCREENSHOT_LANGUAGE"] == "da"
    }

    private func label(_ english: String) -> String {
        guard Self.danish else { return english }
        return ["Latest": "Nyeste", "Library": "Bibliotek"][english] ?? english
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

    private func shoot(_ name: String) {
        sleep(1) // Let focus animations settle.
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = "AppStore-\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func check(_ ok: Bool, _ message: String) {
        if !ok { print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END") }
        XCTAssertTrue(ok, message)
    }

    private func focus(_ element: XCUIElement, pressing direction: XCUIRemote.Button, limit: Int = 8) -> Bool {
        for _ in 0..<limit {
            if element.hasFocus { return true }
            remote.press(direction)
        }
        return element.hasFocus
    }

    private var firstEpisode: XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'episode-'")).firstMatch
    }

    func testAppStoreScreenshots() {
        // 1. Up Next.
        check(firstEpisode.waitForExistence(timeout: 15), "Up Next has no episodes")
        shoot("01-up-next")

        // 2. Now Playing, paused partway in.
        let firstCell = app.cells.containing(.button, identifier: firstEpisode.identifier).firstMatch
        check(
            focus(firstCell, pressing: .down, limit: 1) || focus(firstCell, pressing: .up, limit: 4),
            "Couldn't move focus to the first episode"
        )
        remote.press(.select)
        let state = app.descendants(matching: .any)["tvNowPlaying.state"]
        check(state.waitForExistence(timeout: 10), "Now Playing didn't open")
        sleep(3)
        remote.press(.playPause)
        shoot("02-now-playing")
        remote.press(.menu)
        check(firstEpisode.waitForExistence(timeout: 10), "Menu didn't go back to Up Next")

        // 3 and 4. Latest and Library, through the tab bar.
        for (name, tab) in [("03-latest", label("Latest")), ("04-library", label("Library"))] {
            let button = app.tabBars.buttons[tab]
            check(
                focus(button, pressing: .up, limit: 6) || focus(button, pressing: .right, limit: 4),
                "Couldn't reach the \(tab) tab"
            )
            sleep(1)
            shoot(name)
        }
    }
}
