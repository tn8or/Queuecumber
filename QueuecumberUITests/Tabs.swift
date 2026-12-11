// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import XCTest

extension XCUIApplication {
    /// One of the app's tabs (Up Next, Latest, Library).
    ///
    /// On an ordinary iPhone the tabs are buttons in the tab bar at the
    /// bottom. On iPhone Duo the bar is a capsule at the side, and its tabs
    /// need not be buttons, so look for anything in the bar with that name,
    /// then for a button of that name anywhere.
    func tab(_ name: String) -> XCUIElement {
        let bar = tabBars.firstMatch
        let button = bar.buttons[name]
        if button.waitForExistence(timeout: 5) { return button }
        let named = NSPredicate(format: "label == %@ OR identifier == %@", name, name)
        let inBar = bar.descendants(matching: .any).matching(named).firstMatch
        if inBar.exists { return inBar }
        // The whole accessibility tree, so the CI log shows where the tabs went.
        print("UI-TREE-BEGIN tab \(name)\n\(debugDescription)\nUI-TREE-END")
        return buttons.matching(named).firstMatch
    }
}
