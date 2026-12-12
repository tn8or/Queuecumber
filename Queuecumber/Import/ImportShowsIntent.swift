// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AppIntents
import Feeds
import Observation

/// The Shortcuts action "Import Series": takes feed addresses, opens the app
/// and subscribes to them. The Apple Podcasts Shortcut reads the feed
/// address of every show in the Podcasts library and hands them to it, as
/// Apple Podcasts itself has no export. Nothing leaves the device.
struct ImportShowsIntent: AppIntent {
    static let title: LocalizedStringResource = "Import Series"
    static let openAppWhenRun = true

    @Parameter(title: "Feed Addresses")
    var addresses: [String]

    static var parameterSummary: some ParameterSummary {
        Summary("Import \(\.$addresses) into Queuecumber")
    }

    @MainActor
    func perform() async throws -> some IntentResult {
        // Each item may hold one address, or a whole list as text.
        let found = FeedListImport.addresses(in: addresses.joined(separator: "\n"))
        guard !found.isEmpty else {
            throw ImportShowsError.noAddresses
        }
        ShortcutImport.shared.pending = found
        return .result()
    }
}

enum ImportShowsError: Error, CustomLocalizedStringResourceConvertible {
    case noAddresses

    var localizedStringResource: LocalizedStringResource {
        "No podcast feed addresses were passed to Import Series."
    }
}

/// Addresses handed over by the Shortcut, waiting for the app to show the
/// import. An Add Shows sheet that's already open takes them; otherwise
/// `RootView` opens one for them.
@MainActor
@Observable
final class ShortcutImport {
    static let shared = ShortcutImport()
    var pending: [String]?
    /// How many Add Shows sheets are open (from Up Next or Library).
    var openAddSheets = 0
}

/// The ready-made Apple Podcasts Shortcut, shared from iCloud. The import
/// screen also shows how to build it, for anyone who'd rather not add a
/// shared Shortcut.
enum AppleImportShortcut {
    static let link: URL? = URL(string: "https://www.icloud.com/shortcuts/eec0cbef10894a8da0d76cff1376a808")
}
