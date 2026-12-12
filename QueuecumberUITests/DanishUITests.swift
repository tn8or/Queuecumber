// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// The app in Danish (POD-29). The other UI tests run in English; this one
/// checks that Danish texts are used and takes screenshots to look over.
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
        if !element.waitForExistence(timeout: 5) {
            print("UI-TREE-BEGIN \(what)\n\(app.debugDescription)\nUI-TREE-END")
            screenshot("failure \(what)")
        }
        XCTAssertTrue(element.exists, "\(what) not found")
    }

    func testTheAppIsInDanish() {
        // Tabs.
        let upNext = app.tab("Næste")
        assertExists(upNext, "tab Næste")
        assertExists(app.tab("Nyeste"), "tab Nyeste")
        assertExists(app.tab("Bibliotek"), "tab Bibliotek")
        assertExists(app.buttons["Tilføj podcast"].firstMatch, "button Tilføj podcast")
        screenshot("90 Danish Up Next")

        app.tab("Nyeste").tap()
        screenshot("91 Danish Latest")

        app.tab("Bibliotek").tap()
        screenshot("92 Danish Library")

        // Profile, with the settings.
        assertExists(app.tab("Profil"), "tab Profil")
        app.tab("Profil").tap()
        // Section headers may be shown in capitals.
        assertExists(app.staticTexts.matching(NSPredicate(format: "label ==[c] %@", "Dine emner")).firstMatch, "Your Topics")
        assertExists(
            app.switches.matching(NSPredicate(format: "label == %@", "Afspil næste episode automatisk")).firstMatch,
            "Autoplay switch"
        )
        screenshot("93 Danish Profile")
        app.tab("Næste").tap()

        // Add Shows.
        app.buttons["Tilføj podcast"].firstMatch.tap()
        assertExists(app.buttons["Annuller"].firstMatch, "Cancel button")
        screenshot("95 Danish Add Shows")
    }
}
