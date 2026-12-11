// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CoreTransferable
import Feeds
import Foundation
import Storage
import UniformTypeIdentifiers

/// The subscriptions as an OPML file, for the share sheet.
struct OPMLFile: Transferable {
    var shows: [OPMLExport.Show]

    init(_ podcasts: [Podcast]) {
        shows = podcasts.map { OPMLExport.Show(title: $0.title, feedURL: $0.feedURL) }
    }

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(exportedContentType: UTType(filenameExtension: "opml", conformingTo: .xml) ?? .xml) { file in
            // A folder of its own, so the file keeps its readable name.
            let folder = FileManager.default.temporaryDirectory
                .appendingPathComponent("OPML-\(UUID().uuidString)", isDirectory: true)
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let url = folder.appendingPathComponent(OPMLExport.fileName())
            try OPMLExport.document(for: file.shows).write(to: url, options: .atomic)
            return SentTransferredFile(url)
        }
    }
}
