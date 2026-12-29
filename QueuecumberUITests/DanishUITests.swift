// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The app in Danish (POD-29). The other UI tests run in English; this one
/// checks that Danish texts are used and takes screenshots to look over.
/// What the app shows in Danish, from shared-tests/ui/danish.json, which
/// the Android DanishTest checks too.
private struct Danish: Decodable {
    var tabs: [String]
    var addSeries: String
    var cancel: String
    var yourTopics: String
    var autoplay: String

    /// Read from the repository: the simulator runs on the Mac that built it.
    static func load() throws -> Danish {
        let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
        let data = try Data(contentsOf: root.appendingPathComponent("shared-tests/ui/danish.json"))
        return try JSONDecoder().decode(Danish.self, from: data)
    }
}

final class DanishUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(da)", "-AppleLocale", "da_DK"]
        app.launch()
    }

    private func screenshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func assertExists(_ element: XCUIElement, _ what: String) {
        if !element.waitForExistence(timeout: 30) {
            print("UI-TREE-BEGIN \(what)\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure \(what)")
        }
        XCTAssertTrue(element.exists, "\(what) not found")
    }

    func testTheAppIsInDanish() throws {
        let danish = try Danish.load()
        // Tabs: Up Next, Latest, Library, Profile.
        for tab in danish.tabs {
            assertExists(app.tab(tab), "tab \(tab)")
        }
        let (upNext, latest, library, profile) = (danish.tabs[0], danish.tabs[1], danish.tabs[2], danish.tabs[3])
        assertExists(app.buttons[danish.addSeries].firstMatch, "button \(danish.addSeries)")
        screenshot("90 Danish Up Next")

        app.tab(latest).tap()
        screenshot("91 Danish Latest")

        app.tab(library).tap()
        screenshot("92 Danish Library")

        // Profile, with the settings.
        app.tab(profile).tap()
        // Section headers may be shown in capitals.
        assertExists(app.staticTexts.matching(NSPredicate(format: "label ==[c] %@", danish.yourTopics)).firstMatch, "Your Topics")
        assertExists(
            app.switches.matching(NSPredicate(format: "label == %@", danish.autoplay)).firstMatch,
            "Autoplay switch"
        )
        screenshot("93 Danish Profile")
        app.tab(upNext).tap()

        // Add Series.
        app.buttons[danish.addSeries].firstMatch.tap()
        assertExists(app.buttons[danish.cancel].firstMatch, "Cancel button")
        screenshot("95 Danish Add Series")
    }
}
