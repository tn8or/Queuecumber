// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

extension XCUIApplication {
    /// One of the app's tabs (Up Next, Latest, Library, Profile).
    ///
    /// On an ordinary iPhone the tabs are buttons in the tab bar at the
    /// bottom. On iPhone Duo they are buttons in a capsule at the side, which
    /// the accessibility tree puts outside the (empty) tab bar.
    func tab(_ name: String) -> XCUIElement {
        let button = tabBars.firstMatch.buttons[name]
        if button.waitForExistence(timeout: 2) { return button }
        let elsewhere = buttons.matching(NSPredicate(format: "label == %@", name)).firstMatch
        if elsewhere.exists { return elsewhere }
        // The whole accessibility tree, so the CI log shows where the tabs went.
        print("UI-TREE-BEGIN tab \(name)\n\(debugDescription)\nUI-TREE-END")
        return button
    }

    /// The navigation back button. On an ordinary iPhone it's the first
    /// button in the navigation bar; on iPhone Duo it sits in the column at
    /// the side, outside the bar.
    func backButton() -> XCUIElement {
        let inBar = navigationBars.buttons.firstMatch
        if inBar.waitForExistence(timeout: 2) { return inBar }
        for name in ["BackButton", "Back"] {
            let button = buttons[name].firstMatch
            if button.exists { return button }
        }
        print("UI-TREE-BEGIN back\n\(debugDescription)\nUI-TREE-END")
        return inBar
    }

    /// The element, after swiping up until it is on screen: on a shorter
    /// window, such as iPhone Duo's, a list's lower rows aren't there yet.
    /// It must also be clear of the bottom of the window, where the mini
    /// player floats over the list (and takes the tap) while the element
    /// still counts as hittable.
    func scrolledTo(_ element: XCUIElement) -> XCUIElement {
        for _ in 0..<5 where !(element.exists && element.isHittable && clearOfBottom(element)) {
            swipeUp()
        }
        return element
    }

    private func clearOfBottom(_ element: XCUIElement) -> Bool {
        let window = windows.firstMatch.frame
        guard !window.isEmpty else { return true }
        return element.frame.maxY < window.maxY - 140
    }
}
