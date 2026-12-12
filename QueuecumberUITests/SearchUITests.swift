// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// Searches for a show in Add Shows. The test library answers every search
/// with one made-up show, so no search leaves the simulator.
final class SearchUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-UITestSeed", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
    }

    private func screenshot(_ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testSearchingForAShow() {
        let addShow = app.buttons["Add Show"].firstMatch
        XCTAssertTrue(addShow.waitForExistence(timeout: 30))
        addShow.tap()

        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 30))
        field.tap()
        field.typeText("test\n")

        let found = app.staticTexts["Test Search Result"]
        if !found.waitForExistence(timeout: 30) {
            print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure")
        }
        XCTAssertTrue(found.exists)
        XCTAssertTrue(app.buttons["search.subscribe"].exists)
        screenshot("10 Search results")
    }
}
