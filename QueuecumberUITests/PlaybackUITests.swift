// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import UIKit
import XCTest

/// Taps through the player with the app's built-in test library (one show,
/// three 20-second clips) and saves a screenshot at each step.
final class PlaybackUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        // Upright to start with, whatever the last test left: a landscape
        // test that fails halfway leaves the simulator sideways, and then
        // its retry (and every test after it) opens the player full screen.
        XCUIDevice.shared.orientation = .portrait
        app = XCUIApplication()
        // A fixed language and region, so labels like "1.5×" don't depend
        // on the Mac running the tests (a Danish one shows "1,5×").
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
    }

    private func screenshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func episodeRow(_ index: Int) -> XCUIElement {
        app.buttons["episode-uitest-\(index)"]
    }

    private func waitFor(_ predicate: String, _ element: XCUIElement, timeout: TimeInterval = 30) {
        let expectation = XCTNSPredicateExpectation(predicate: NSPredicate(format: predicate), object: element)
        let result = XCTWaiter.wait(for: [expectation], timeout: timeout)
        if result != .completed {
            // The whole accessibility tree, so the CI log shows what was on screen.
            print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure")
        }
        XCTAssertEqual(result, .completed, "\(element) never matched \(predicate)")
    }

    func testPlayingThroughTheQueue() {
        // Up Next lists the three episodes, newest first.
        XCTAssertTrue(episodeRow(0).waitForExistence(timeout: 30))
        XCTAssertTrue(episodeRow(1).exists)
        XCTAssertTrue(episodeRow(2).exists)
        XCTAssertLessThan(episodeRow(0).frame.minY, episodeRow(1).frame.minY)
        screenshot("01 Up Next")

        // Tapping an episode plays it; the mini player follows.
        episodeRow(0).tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        waitFor("label CONTAINS 'First Episode'", miniInfo)
        waitFor("label == 'Pause'", app.buttons["miniPlayer.playPause"])
        screenshot("02 Playing")

        // The full player.
        miniInfo.tap()
        let title = app.staticTexts["nowPlaying.title"]
        XCTAssertTrue(title.waitForExistence(timeout: 30))
        XCTAssertEqual(title.label, "First Episode")
        screenshot("03 Now Playing")

        // Pause and play again.
        let playPause = app.buttons["nowPlaying.playPause"]
        playPause.tap()
        waitFor("label == 'Play'", playPause)
        playPause.tap()
        waitFor("label == 'Pause'", playPause)

        // Speed for this show.
        app.buttons["nowPlaying.speed"].tap()
        app.buttons["1.5×"].tap()
        waitFor("value == '1.5×'", app.buttons["nowPlaying.speed"])
        screenshot("04 Speed 1.5x")

        // Skipping past the end finishes the episode: it's marked played,
        // and with autoplay off the next one waits, paused.
        app.buttons["nowPlaying.skipForward"].tap()
        waitFor("label == 'Second Episode'", title, timeout: 30)
        waitFor("label == 'Play'", playPause)
        screenshot("05 Finished, next waiting")

        // The finished episode has left the queue.
        app.buttons["nowPlaying.close"].tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: episodeRow(0))
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 30), .completed)
        // The list may still be redrawing as the player sheet closes.
        waitFor("exists == true", episodeRow(1), timeout: 30)
        XCTAssertTrue(episodeRow(2).exists)
        screenshot("06 Queue after")
    }

    func testBrowsingLatestAndLibrary() {
        XCTAssertTrue(episodeRow(0).waitForExistence(timeout: 30))

        // Latest: every episode, newest first.
        app.tab("Latest").tap()
        let latestFirst = app.buttons["latest-uitest-0"]
        XCTAssertTrue(latestFirst.waitForExistence(timeout: 30))
        XCTAssertTrue(app.buttons["latest-uitest-2"].exists)
        screenshot("07 Latest")

        // Long press: the episode menu.
        latestFirst.press(forDuration: 1)
        XCTAssertTrue(app.buttons["Play Next"].waitForExistence(timeout: 30))
        screenshot("08 Episode menu")
        app.buttons["Mark as Played"].tap()

        // Marked played, it leaves Up Next.
        app.tab("Up Next").tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: episodeRow(0))
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 30), .completed)

        // Library: the show and its page.
        app.tab("Library").tap()
        let show = app.buttons["show-Test Show"]
        XCTAssertTrue(show.waitForExistence(timeout: 30))
        screenshot("09 Library")
        show.tap()
        XCTAssertTrue(app.staticTexts["Episodes"].waitForExistence(timeout: 30) || app.buttons["Unsubscribe"].exists)
        screenshot("10 Show")

        // Settings, on the Profile tab.
        app.tab("Profile").tap()
        let accent = app.scrolledTo(app.buttons["settings.accent"])
        XCTAssertTrue(accent.waitForExistence(timeout: 30))
        screenshot("11 Settings")

        // The accent colour follows the setting at once.
        accent.tap()
        // The color list is pushed onto the Profile tab's stack; on iPad it
        // can take a moment.
        waitFor("exists == true", app.buttons["Orange"])
        app.buttons["Orange"].tap()
        // Picking a color goes back to Profile by itself.
        XCTAssertTrue(app.buttons["settings.accent"].waitForExistence(timeout: 30))
        screenshot("11b Orange accent")

        // After a restart, everything starts in the chosen color.
        app.terminate()
        app.launch()
        app.tab("Profile").tap()
        XCTAssertTrue(app.scrolledTo(app.buttons["settings.accent"]).waitForExistence(timeout: 30))
        screenshot("11c Orange after restart")
        // Back to the default for the tests that follow.
        app.buttons["settings.accent"].tap()
        waitFor("exists == true", app.buttons["Cucumber"])
        app.buttons["Cucumber"].tap()
        XCTAssertTrue(app.buttons["settings.accent"].waitForExistence(timeout: 30))
    }

    func testFindingMoreAboutATopicYouHeard() {
        XCTAssertTrue(episodeRow(0).waitForExistence(timeout: 30))

        // Nothing played yet: no topics on the Profile tab.
        app.tab("Profile").tap()
        let anyTopic = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'topic-'")).firstMatch
        XCTAssertFalse(anyTopic.exists)

        // Play an episode; its topics are under All Topics on the Profile
        // tab, as one episode doesn't confirm them.
        app.tab("Up Next").tap()
        episodeRow(0).tap()
        waitFor("label == 'Pause'", app.buttons["miniPlayer.playPause"])
        app.buttons["miniPlayer.playPause"].tap()
        app.tab("Profile").tap()
        waitFor("exists == true", app.buttons["profile.allTopics"], timeout: 30)
        XCTAssertFalse(anyTopic.exists)
        screenshot("16 Profile with topics")
        app.buttons["profile.allTopics"].tap()
        waitFor("exists == true", anyTopic)
        screenshot("16b All Topics")

        // A topic lists the episodes of your shows about it.
        anyTopic.tap()
        waitFor("exists == true", app.buttons["topicEpisode-uitest-0"])
        screenshot("17 Topic")

        // And searches for shows about it, with one tap.
        app.buttons["topic.searchShows"].tap()
        waitFor("exists == true", app.staticTexts["Test Search Result"])
        screenshot("18 Topic search")
    }

    func testSharingAShowAndAnEpisode() {
        XCTAssertTrue(episodeRow(0).waitForExistence(timeout: 30))

        // An episode, from its long-press menu in Up Next.
        episodeRow(0).press(forDuration: 1)
        XCTAssertTrue(app.buttons["Share Episode"].waitForExistence(timeout: 30))
        screenshot("15 Episode menu with Share")

        // In Now Playing: play it from the menu. (The mini player's button
        // is also labelled "Play" while nothing plays.)
        app.buttons.matching(NSPredicate(format: "label == 'Play' AND identifier != 'miniPlayer.playPause'")).firstMatch.tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        waitFor("label CONTAINS 'First Episode'", miniInfo)
        miniInfo.tap()
        XCTAssertTrue(app.buttons["share.episode"].waitForExistence(timeout: 30))
        app.buttons["nowPlaying.close"].tap()

        // A show, from its page in the Library.
        app.tab("Library").tap()
        let show = app.buttons["show-Test Show"]
        XCTAssertTrue(show.waitForExistence(timeout: 30))
        show.tap()
        XCTAssertTrue(app.buttons["share.show"].waitForExistence(timeout: 30))
        screenshot("17 Show with Share")
    }

    /// Plays the first episode and opens the full player.
    private func openPlayer() {
        XCTAssertTrue(episodeRow(0).waitForExistence(timeout: 30))
        episodeRow(0).tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        waitFor("label CONTAINS 'First Episode'", miniInfo)
        miniInfo.tap()
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))
    }

    /// Tapping the series' name under the title does what the series
    /// button does.
    func testTheSeriesNameInThePlayerOpensTheSeries() {
        openPlayer()
        let name = app.buttons["nowPlaying.seriesName"]
        waitFor("label == 'Test Show'", name)
        name.tap()
        waitFor("exists == true", app.buttons["share.show"])
    }

    /// An episode that ends while its series is open doesn't close the
    /// page: only picking an episode there does.
    func testTheSeriesStaysOpenWhenTheEpisodeEnds() {
        openPlayer()
        app.buttons["nowPlaying.series"].tap()
        let share = app.buttons["share.show"]
        waitFor("exists == true", share)

        // The test episode lasts 20 seconds.
        let closed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: share)
        XCTAssertEqual(XCTWaiter.wait(for: [closed], timeout: 25), .timedOut, "the series' page closed by itself")

        // It did end: back in the player, the next one waits.
        let back = app.buttons["BackButton"].firstMatch
        (back.exists ? back : app.backButton()).tap()
        waitFor("label == 'Second Episode'", app.staticTexts["nowPlaying.title"])
    }

    /// The player opens the playing episode's series; picking another
    /// episode there plays it and brings the player back.
    func testPlayerGoesToTheSeries() {
        openPlayer()
        let title = app.staticTexts["nowPlaying.title"]

        app.buttons["nowPlaying.series"].tap()
        XCTAssertTrue(app.buttons["share.show"].waitForExistence(timeout: 30))
        screenshot("18 Series from the player")

        let other = app.buttons["showEpisode-uitest-1"]
        XCTAssertTrue(other.waitForExistence(timeout: 30))
        other.tap()
        waitFor("label == 'Second Episode'", title)
        screenshot("19 Back in the player")
    }

    func testUpNextLongPressOpensAMenuAndSkips() {
        XCTAssertTrue(episodeRow(2).waitForExistence(timeout: 30))

        // A long press opens the menu instead of playing.
        episodeRow(2).press(forDuration: 1)
        let skip = app.buttons["Skip This Episode"]
        XCTAssertTrue(skip.waitForExistence(timeout: 30))
        XCTAssertTrue(app.buttons["Less From This Series"].exists)
        screenshot("14 Up Next menu")
        XCTAssertEqual(app.buttons["miniPlayer.playPause"].isEnabled, false, "nothing should be playing")

        // Skipping takes just that episode out.
        skip.tap()
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: episodeRow(2))
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 30), .completed)
        XCTAssertTrue(episodeRow(0).exists)
        XCTAssertTrue(episodeRow(1).exists)
    }

    func testScrubbingAVideoLandsWhereReleased() {
        app.terminate()
        app.launchArguments += ["-UITestVideo"]
        app.launch()

        let row = app.buttons["episode-uitest-video"]
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        row.tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        waitFor("label CONTAINS 'Video Episode'", miniInfo)
        miniInfo.tap()
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))

        // Paused, so the time only moves when we move it.
        let playPause = app.buttons["nowPlaying.playPause"]
        waitFor("label == 'Pause'", playPause)
        playPause.tap()
        waitFor("label == 'Play'", playPause)

        // The clip is 20 seconds: three quarters in is 0:00:15.
        let scrubber = app.sliders["nowPlaying.scrubber"]
        waitFor("isEnabled == true", scrubber)
        scrubber.adjust(toNormalizedSliderPosition: 0.75)
        let elapsed = app.staticTexts["nowPlaying.elapsed"]
        let remaining = app.staticTexts["nowPlaying.remaining"]
        waitFor("label IN {'0:00:14', '0:00:15', '0:00:16'}", elapsed)
        waitFor("label IN {'-0:00:04', '-0:00:05', '-0:00:06'}", remaining)
        screenshot("12b Video scrubbed to 0:15")

        // It stays there once the seek has landed, rather than going back.
        sleep(2)
        XCTAssertTrue(["0:00:14", "0:00:15", "0:00:16"].contains(elapsed.label), "elapsed is \(elapsed.label)")

        // Playing, a scrub back to 0:00:05 plays on from there, not from
        // where it was.
        playPause.tap()
        waitFor("label == 'Pause'", playPause)
        scrubber.adjust(toNormalizedSliderPosition: 0.25)
        waitFor("label IN {'0:00:04', '0:00:05', '0:00:06', '0:00:07', '0:00:08'}", elapsed)
        XCTAssertEqual(playPause.label, "Pause")
        screenshot("12c Video scrubbed back while playing")
    }

    func testVideoGoesFullScreenInLandscape() throws {
        app.terminate()
        app.launchArguments += ["-UITestVideo"]
        app.launch()

        let row = app.buttons["episode-uitest-video"]
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        row.tap()
        let miniInfo = app.descendants(matching: .any)["miniPlayer.info"]
        waitFor("label CONTAINS 'Video Episode'", miniInfo)
        miniInfo.tap()
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))
        screenshot("12 Video, portrait")

        if UIDevice.current.userInterfaceIdiom == .pad {
            // An iPad keeps the whole player in landscape, video included.
            // The iPad simulator reports an empty window frame, so this checks
            // the player rather than the window's shape. Whether the app's
            // window really turns needs a check on a real iPad.
            XCUIDevice.shared.orientation = .landscapeLeft
            sleep(2)
            XCTAssertTrue(app.staticTexts["nowPlaying.title"].exists)
            XCTAssertFalse(app.descendants(matching: .any)["nowPlaying.fullScreenVideo"].exists)
            screenshot("13 Video, landscape")
            app.buttons["nowPlaying.close"].tap()
            XCTAssertTrue(row.waitForExistence(timeout: 30))
            XCUIDevice.shared.orientation = .portrait
            return
        }

        // Turned sideways, the video fills the screen.
        XCUIDevice.shared.orientation = .landscapeLeft
        let landscape = XCTNSPredicateExpectation(
            predicate: NSPredicate { _, _ in
                let frame = self.app.windows.firstMatch.frame
                return frame.width > frame.height
            },
            object: nil
        )
        let turned = XCTWaiter.wait(for: [landscape], timeout: 15) == .completed
        if !turned && XCUIScreen.screens.count > 1 {
            // iPhone Duo (two displays): its simulator takes the orientation
            // but never turns the app's window, so there is no landscape to
            // test here. The player goes full screen on its shape, which
            // ordinary iPhones test.
            XCUIDevice.shared.orientation = .portrait
            throw XCTSkip("The iPhone Duo simulator doesn't turn the app when XCUIDevice.orientation changes.")
        }
        XCTAssertTrue(turned, "the window never turned to landscape")
        waitFor("exists == true", app.descendants(matching: .any)["nowPlaying.fullScreenVideo"], timeout: 30)
        XCTAssertFalse(app.staticTexts["nowPlaying.title"].exists)
        // Let the rotation finish before looking at it.
        sleep(1)
        let video = app.descendants(matching: .any)["nowPlaying.fullScreenVideo"].frame
        let window = app.windows.firstMatch.frame
        XCTAssertGreaterThan(video.width, window.width * 0.9, "the video should fill the width")
        screenshot("13 Video, landscape")

        // Back upright, the full player returns.
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))
        app.buttons["nowPlaying.close"].tap()

        // Outside the player the app stays upright.
        XCUIDevice.shared.orientation = .landscapeLeft
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        let upright = app.windows.firstMatch.frame
        XCTAssertGreaterThan(upright.height, upright.width)
        XCUIDevice.shared.orientation = .portrait
    }
}
