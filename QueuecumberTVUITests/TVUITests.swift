// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The Apple TV app, driven with the Siri Remote, on the UI test library
/// (`-UITestSeed`: one show, three short local clips, no iCloud).
final class TVUITests: XCTestCase {
    private var app: XCUIApplication!
    private var remote: XCUIRemote { XCUIRemote.shared }

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
    }

    private func screenshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func check(_ ok: Bool, _ message: String) {
        if !ok {
            print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure")
        }
        XCTAssertTrue(ok, message)
    }

    /// Presses `direction` until `element` has focus, at most `limit` times.
    private func focus(_ element: XCUIElement, pressing direction: XCUIRemote.Button, limit: Int = 8) -> Bool {
        for _ in 0..<limit {
            if element.hasFocus { return true }
            remote.press(direction)
        }
        return element.hasFocus
    }

    private func episodeRow(_ index: Int) -> XCUIElement {
        app.buttons["episode-uitest-\(index)"]
    }

    /// The list cell around an episode row: on tvOS the cell, not the button, has focus.
    private func episodeCell(_ index: Int) -> XCUIElement {
        app.cells.containing(.button, identifier: "episode-uitest-\(index)").firstMatch
    }

    func testFirstLaunchAsksForICloudSync() {
        app.launchArguments.append("-UITestOnboarding")
        app.launch()

        let notNow = app.buttons["Not Now"]
        check(notNow.waitForExistence(timeout: 15), "The iCloud question never appeared")
        check(app.buttons["Turn On iCloud Sync"].exists, "No button to turn on iCloud sync")
        screenshot("onboarding")

        check(focus(notNow, pressing: .right), "Couldn't move focus to Not Now")
        remote.press(.select)

        // Gone, and Up Next is behind it.
        check(episodeRow(0).waitForExistence(timeout: 10), "Up Next didn't show after Not Now")
        check(!notNow.exists, "The iCloud question stayed up")
    }

    func testUpNextPlaysWithTheRemote() {
        app.launch()

        let first = episodeRow(0)
        check(first.waitForExistence(timeout: 15), "Up Next has no episodes")
        check(episodeRow(2).exists, "Up Next should list all three episodes")
        screenshot("up-next")

        // Down leaves the tab bar for the list; up again if it went past the first row.
        let firstCell = episodeCell(0)
        check(
            focus(firstCell, pressing: .down, limit: 1) || focus(firstCell, pressing: .up, limit: 4),
            "Couldn't move focus to the first episode"
        )
        remote.press(.select)

        // Choosing it plays it and opens Now Playing.
        let state = app.descendants(matching: .any)["tvNowPlaying.state"]
        check(state.waitForExistence(timeout: 10), "Now Playing didn't open")
        check(
            XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == 'Playing'"), object: state)], timeout: 10) == .completed,
            "The episode didn't start playing"
        )
        screenshot("now-playing")

        // Play/pause on the remote pauses it.
        remote.press(.playPause)
        check(
            XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == 'Paused'"), object: state)], timeout: 10) == .completed,
            "Play/pause on the remote didn't pause"
        )

        // Menu closes the player and goes back to Up Next.
        remote.press(.menu)
        check(first.waitForExistence(timeout: 10), "Menu didn't go back to Up Next")
    }

    func testProfileShowsACodeForThePhone() {
        app.launch()
        check(episodeRow(0).waitForExistence(timeout: 15), "Up Next has no episodes")

        let tab = app.tabBars.buttons["Profile"]
        check(
            focus(tab, pressing: .right, limit: 6) || focus(tab, pressing: .up, limit: 4) || focus(tab, pressing: .right, limit: 6),
            "Couldn't reach the Profile tab"
        )
        let connect = app.descendants(matching: .any)["tvSync.connect"].firstMatch
        let cell = app.cells.containing(.any, identifier: "tvSync.connect").firstMatch
        // The tab has focus before its screen is up. Down before then goes into Up Next, and stays there.
        check(connect.waitForExistence(timeout: 10), "Profile didn't show Connect to Your Phone")
        for _ in 0..<15 where !((connect.exists && connect.hasFocus) || (cell.exists && cell.hasFocus)) { remote.press(.down) }
        check((connect.exists && connect.hasFocus) || (cell.exists && cell.hasFocus), "Couldn't reach Connect to Your Phone")
        screenshot("sync-between-devices")
        remote.press(.select)

        let code = app.descendants(matching: .any)["QR code for your phone to scan"].firstMatch
        check(code.waitForExistence(timeout: 10), "No code for the phone")
        check(app.staticTexts["Waiting for your phone…"].exists, "Not waiting for the phone")
        screenshot("connect-to-your-phone")

        remote.press(.menu)
        check(cell.waitForExistence(timeout: 10) || connect.exists, "Menu didn't go back to Profile")
    }
}
