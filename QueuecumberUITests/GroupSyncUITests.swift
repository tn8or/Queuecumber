// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

/// Sync Between Devices on Profile, with the server played by the app
/// itself (`StubSyncFolder`).
final class GroupSyncUITests: XCTestCase {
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

    private func expect(_ element: XCUIElement, _ message: String, file: StaticString = #filePath, line: UInt = #line) {
        guard !element.waitForExistence(timeout: 20) else { return }
        print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
        screenshot("failure")
        XCTFail(message, file: file, line: line)
    }

    /// Taps the field, and says so if that doesn't give it the keyboard.
    private func startTyping(in field: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        field.tap()
        let focused = expectation(for: NSPredicate(format: "hasKeyboardFocus == true"), evaluatedWith: field)
        guard XCTWaiter().wait(for: [focused], timeout: 10) != .completed else { return }
        print("UI-TREE-BEGIN\n\(app.debugDescription)\nUI-TREE-END")
        screenshot("failure")
        XCTFail("A tap on the field didn't give it the keyboard", file: file, line: line)
    }

    private var status: XCUIElement { app.staticTexts["groupSync.status"] }

    func testStartingConnectingAndTurningOff() {
        app.tab("Profile").tap()
        app.scrolledTo(app.buttons["groupSync.start"]).tap()

        let connect = app.buttons["groupSync.connect"]
        expect(connect, "Sync didn't start")
        XCTAssertTrue(status.label.hasPrefix("Synced"), status.label)
        screenshot("30 Sync Between Devices on")

        app.scrolledTo(connect).tap()
        let shown = app.staticTexts["groupSync.code"]
        expect(shown, "No code to connect with")
        XCTAssertTrue(app.images["QR code for connecting another device"].exists)
        // Not scrolled to: that hides the bar with Done on iPhone Duo.
        XCTAssertTrue(app.buttons["groupSync.scanTV"].exists, "No way to let an Apple TV in")
        let code = shown.label
        screenshot("31 Connect another device")
        app.buttons["Done"].firstMatch.tap()

        app.scrolledTo(app.buttons["groupSync.leave"]).tap()
        let confirm = app.buttons["Turn Off"].firstMatch
        expect(confirm, "Turning off isn't confirmed")
        confirm.tap()

        // The group still exists: the code brings this device back.
        let join = app.buttons["groupSync.join"]
        expect(join, "Sync didn't turn off")
        app.scrolledTo(join).tap()
        let field = app.textViews["groupSync.codeField"]
        expect(field, "No field for the code")
        startTyping(in: field)
        field.typeText(String(code.dropLast()))
        app.buttons["groupSync.useCode"].tap()
        expect(app.staticTexts["groupSync.codeProblem"], "Half a code was taken")
        screenshot("32 Connect to another device, typo")
        // The last character, which was left out.
        field.typeText(String(code.suffix(1)))
        app.buttons["groupSync.useCode"].tap()
        expect(connect, "The code didn't bring the device back")
    }

    func testDashesComeByThemselvesWhileTypingACode() {
        app.tab("Profile").tap()
        app.scrolledTo(app.buttons["groupSync.join"]).tap()
        let field = app.textViews["groupSync.codeField"]
        expect(field, "No field for the code")
        startTyping(in: field)
        field.typeText("abcdefghjkm")
        XCTAssertEqual(field.value as? String, "ABCDE-FGHJK-M")
        screenshot("33 Code with dashes")
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4))
        XCTAssertEqual(field.value as? String, "ABCDE-FG")

        // Correcting a typo further back: the cursor stays where it was. The
        // arrow keys only move it on iPad; where it goes is also in
        // shared-tests/sync/typing.json.
        guard UIDevice.current.userInterfaceIdiom == .pad else { return }
        for _ in 0..<3 { field.typeKey(.leftArrow, modifierFlags: []) }
        field.typeText(XCUIKeyboardKey.delete.rawValue)
        XCTAssertEqual(field.value as? String, "ABCDF-G")
        field.typeText("x")
        XCTAssertEqual(field.value as? String, "ABCDX-FG")
        // Right after the dash, delete takes the character before it.
        field.typeKey(.rightArrow, modifierFlags: [])
        field.typeText(XCUIKeyboardKey.delete.rawValue)
        XCTAssertEqual(field.value as? String, "ABCDF-G")
    }

    /// Opening the app gets what the other devices did meanwhile.
    func testSyncsWhenTheAppOpens() {
        app.terminate()
        app.launchArguments.append("-UITestInGroup")
        app.launch()

        app.tab("Profile").tap()
        let shown = app.scrolledTo(status)
        expect(shown, "Not in a group")
        let synced = expectation(for: NSPredicate(format: "label BEGINSWITH 'Synced'"), evaluatedWith: shown)
        if XCTWaiter().wait(for: [synced], timeout: 20) != .completed { XCTFail(shown.label) }
    }
}
