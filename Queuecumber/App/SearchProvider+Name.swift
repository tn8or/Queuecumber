// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Search

extension SearchProvider {
    /// The provider's name, as shown in Settings and under search results.
    var name: String {
        switch self {
        case .podcastIndex: String(localized: "Podcast Index")
        case .apple: String(localized: "Apple Podcasts")
        }
    }
}
