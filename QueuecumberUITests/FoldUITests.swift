// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The player on an iPhone Duo standing half folded, like a small laptop.
/// Folds the simulator's hinge, which only an iPhone Duo has: every other
/// device skips these tests.
final class FoldUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() {
        // Closed and upright, as every other test expects to find it.
        hinge?.setValue(0, forKey: "angle")
        XCUIDevice.shared.orientation = .portrait
    }

    /// `XCUIDevice.hinge`, looked up by name: it came with Xcode 27.3, and
    /// the tests should still build with an older one.
    private var hinge: NSObject? {
        let device = XCUIDevice.shared
        guard device.responds(to: NSSelectorFromString("hinge")) else { return nil }
        return device.value(forKey: "hinge") as? NSObject
    }

    private func fold(to degrees: Double) {
        hinge?.setValue(degrees * .pi / 180, forKey: "angle")
    }

    /// Opens the phone with the fold running across, plays the episode and
    /// opens the player.
    private func openPlayer(episode: String, arguments: [String] = []) throws {
        guard hinge != nil else { throw XCTSkip("Only an iPhone Duo, in Xcode 27.3 or later, has a hinge to fold.") }
        app = XCUIApplication()
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"] + arguments
        app.launch()
        fold(to: 180)
        XCUIDevice.shared.orientation = .landscapeLeft
        let row = app.buttons[episode]
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        row.tap()
        waitUntil("the episode plays") { self.app.buttons["miniPlayer.playPause"].label == "Pause" }
        app.descendants(matching: .any)["miniPlayer.info"].tap()
        XCTAssertTrue(title.waitForExistence(timeout: 30))
    }

    private var title: XCUIElement { app.staticTexts["nowPlaying.title"] }
    private var playPause: XCUIElement { app.buttons["nowPlaying.playPause"] }
    /// The hinge runs across the middle of the screen.
    private var middle: CGFloat { app.windows.firstMatch.frame.midY }

    private func waitUntil(_ what: String, _ condition: @escaping () -> Bool) {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in condition() }, object: nil)
        let result = XCTWaiter.wait(for: [expectation], timeout: 15)
        if result != .completed {
            print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure")
        }
        XCTAssertEqual(result, .completed, "never happened: \(what)")
    }

    private func screenshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testControlsMoveBelowTheFold() throws {
        try openPlayer(episode: "episode-uitest-0")
        let flat = title.frame.minY
        XCTAssertLessThan(flat, playPause.frame.minY)

        fold(to: 100)
        waitUntil("the title is below the fold") { self.title.frame.minY > self.middle && self.title.frame.minY > flat }
        XCTAssertTrue(playPause.isHittable)
        XCTAssertLessThan(app.buttons["nowPlaying.series"].frame.maxY, app.windows.firstMatch.frame.maxY)
        XCTAssertEqual(playPause.label, "Pause", "folding shouldn't stop playback")
        screenshot("40 Half folded")

        // Opened again, the usual player is back.
        fold(to: 180)
        waitUntil("the title is back where it was") { abs(self.title.frame.minY - flat) < 1 }
        XCTAssertEqual(playPause.label, "Pause")
    }

    func testVideoStaysAboveTheFold() throws {
        try openPlayer(episode: "episode-uitest-video", arguments: ["-UITestVideo"])
        fold(to: 100)
        waitUntil("the title is below the fold") { self.title.frame.minY > self.middle }
        let picture = app.descendants(matching: .any)["nowPlaying.picture"]
        XCTAssertTrue(picture.exists)
        XCTAssertGreaterThan(picture.frame.height, 100)
        XCTAssertLessThan(picture.frame.maxY, middle)
        screenshot("41 Half folded, video")
    }

    /// With the largest text size, half the screen can't show everything at
    /// once, but every button can be scrolled to.
    func testLargestTextStillReachesEveryButton() throws {
        try openPlayer(
            episode: "episode-uitest-0",
            arguments: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        )
        fold(to: 100)
        waitUntil("the title is below the fold") { self.title.frame.minY > self.middle }
        screenshot("42 Half folded, largest text")
        let series = app.buttons["nowPlaying.series"]
        title.swipeUp()
        waitUntil("the last row is on screen") {
            series.isHittable && series.frame.maxY < self.app.windows.firstMatch.frame.maxY
        }
        XCTAssertGreaterThan(series.frame.minY, middle)
        screenshot("43 Half folded, largest text, scrolled")
    }
}
