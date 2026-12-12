// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import SwiftUI

/// How to bring your shows over from Apple Podcasts, which has no export:
/// a Shortcut reads the feed addresses from the Podcasts library on this
/// device and hands them to Queuecumber's "Import Series" action.
struct AppleImportView: View {
    var body: some View {
        Form {
            if let link = AppleImportShortcut.link {
                Section {
                    Link(destination: link) {
                        Label("Add the Shortcut", systemImage: "square.2.layers.3d")
                    }
                    .accessibilityIdentifier("appleImport.addShortcut")
                } footer: {
                    Text("Then run it. When iOS asks whether the Shortcut may share your podcasts with Queuecumber, choose Allow Once or Always Allow. Queuecumber opens and subscribes to every series.")
                }
            }

            Section {
                Text("1. In the Shortcuts app, tap **+** to make a new Shortcut.")
                Text("2. Add **Get Podcasts from Library** (from Podcasts).")
                Text("3. Add **Get Details of Podcasts** and choose **Feed URL**.")
                Text("4. Add **Import Series** (from Queuecumber).")
                Text("5. Run it, and allow it to share your podcasts with Queuecumber.")
            } header: {
                Text(AppleImportShortcut.link == nil ? "Make the Shortcut" : "Or make it yourself")
            } footer: {
                Text("Everything happens on this device: the list goes straight from Apple Podcasts to Queuecumber. Paid series bought in Apple Podcasts only play in Apple's app and can't be brought over.")
            }
        }
        .navigationTitle("Apple Podcasts")
        .navigationBarTitleDisplayMode(.inline)
    }
}

#Preview {
    NavigationStack { AppleImportView() }
}
