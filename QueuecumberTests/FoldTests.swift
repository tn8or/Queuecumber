// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CoreGraphics
import Testing
@testable import Queuecumber

/// Which folds the player splits around.
struct FoldTests {
    private let size = CGSize(width: 700, height: 960)

    @Test func aFoldAcrossTheMiddleSplitsTheView() {
        let fold = CGRect(x: 0, y: 460, width: 700, height: 40)
        #expect(Fold.across([fold], in: size) == fold)
    }

    @Test func noFoldNoSplit() {
        #expect(Fold.across([], in: size) == nil)
    }

    @Test func halvesSideBySideAreLeftAlone() {
        #expect(Fold.across([CGRect(x: 330, y: 0, width: 40, height: 960)], in: size) == nil)
    }

    @Test func aFoldNearAnEdgeIsLeftAlone() {
        #expect(Fold.across([CGRect(x: 0, y: 100, width: 700, height: 40)], in: size) == nil)
        #expect(Fold.across([CGRect(x: 0, y: 800, width: 700, height: 40)], in: size) == nil)
    }
}
