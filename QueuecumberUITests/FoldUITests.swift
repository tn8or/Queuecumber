// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// PROBE, not to be merged: what the player looks like in each pose.
final class FoldUITests: XCTestCase {
    private func hinge() throws -> NSObject {
        let device = XCUIDevice.shared
        guard device.responds(to: NSSelectorFromString("hinge")), let hinge = device.value(forKey: "hinge") as? NSObject else {
            throw XCTSkip("no hinge")
        }
        return hinge
    }

    private func probe(_ mode: String, video: Bool) throws {
        let hinge = try hinge()
        let app = XCUIApplication()
        XCUIDevice.shared.orientation = .portrait
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-Probe\(mode)"] + (video ? ["-UITestVideo"] : [])
        app.launch()
        let row = app.buttons[video ? "episode-uitest-video" : "episode-uitest-0"]
        XCTAssertTrue(row.waitForExistence(timeout: 30))
        row.tap()
        sleep(1)
        app.descendants(matching: .any)["miniPlayer.info"].tap()
        XCTAssertTrue(app.staticTexts["nowPlaying.title"].waitForExistence(timeout: 30))
        for (name, orientation) in [("portrait", UIDeviceOrientation.portrait), ("left", .landscapeLeft), ("right", .landscapeRight)] {
            for angle in [180.0, 100.0] {
                hinge.setValue(angle * .pi / 180, forKey: "angle")
                XCUIDevice.shared.orientation = orientation
                sleep(2)
                print("PROBE \(mode) video=\(video) \(name) \(angle) angle=\(hinge.value(forKey: "angle") ?? "?") window=\(app.windows.firstMatch.frame) title=\(app.staticTexts["nowPlaying.title"].exists ? app.staticTexts["nowPlaying.title"].frame : .null) play=\(app.buttons["nowPlaying.playPause"].exists ? app.buttons["nowPlaying.playPause"].frame : .null)")
                print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
                let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
                a.name = "P \(mode) \(video ? "video" : "audio") \(name) \(Int(angle))"
                a.lifetime = .keepAlways
                add(a)
            }
        }
        hinge.setValue(0, forKey: "angle")
        XCUIDevice.shared.orientation = .portrait
    }

    func testSheetAudio() throws { try probe("Sheet", video: false) }
    func testSheetVideo() throws { try probe("Sheet", video: true) }
    func testPageAudio() throws { try probe("Page", video: false) }
    func testCoverAudio() throws { try probe("Cover", video: false) }
    func testCoverVideo() throws { try probe("Cover", video: true) }
}
