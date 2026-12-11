// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The Apple Podcasts import screen and the OPML export in Library.
final class ImportUITests: XCTestCase {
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

    private func dumpOnFailure(_ found: Bool) {
        if !found {
            print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure")
        }
    }

    func testAppleImportExplainsTheShortcut() {
        let addShow = app.buttons["Add Show"].firstMatch
        XCTAssertTrue(addShow.waitForExistence(timeout: 10))
        addShow.tap()

        let appleImport = app.buttons["addShow.appleImport"]
        XCTAssertTrue(appleImport.waitForExistence(timeout: 5))
        appleImport.tap()

        let step = app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", "Get Podcasts from Library")).firstMatch
        let found = step.waitForExistence(timeout: 5)
        dumpOnFailure(found)
        XCTAssertTrue(found)
        XCTAssertTrue(app.descendants(matching: .any)["appleImport.addShortcut"].firstMatch.exists)
        screenshot("20 Import from Apple Podcasts")
    }

    func testLibraryOffersOPMLExport() {
        app.tabBars.buttons["Library"].firstMatch.tap()
        let export = app.buttons["library.exportOPML"]
        if !export.waitForExistence(timeout: 5) {
            app.swipeUp()
        }
        let found = export.waitForExistence(timeout: 5)
        dumpOnFailure(found)
        XCTAssertTrue(found)
        screenshot("21 Library with OPML export")
    }
}
