// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Storage
import SwiftUI
import UIKit

/// Shares a series: its Apple Podcasts page, or its website, or a public
/// feed. Hidden when there's nothing safe to share (a private feed without
/// a website). See `AppModel+Share`.
struct ShareShowButton: View {
    @Environment(AppModel.self) private var model
    let show: Podcast

    var body: some View {
        if model.canShare(show) {
            ShareButton(title: "Share Series", identifier: "share.show") {
                await model.shareLink(for: show)
            }
        }
    }
}

/// Shares an episode: its Apple Podcasts page, or its web page, or for a
/// public feed the media file. Hidden when there's nothing safe to share.
struct ShareEpisodeButton: View {
    @Environment(AppModel.self) private var model
    let episode: Episode

    var body: some View {
        if model.canShare(episode) {
            ShareButton(title: "Share Episode", identifier: "share.episode") {
                await model.shareLink(for: episode)
            }
        }
    }
}

/// A button that finds the link (which may take a lookup), then opens the
/// share sheet with it.
private struct ShareButton: View {
    let title: LocalizedStringKey
    let identifier: String
    let link: () async -> URL?
    @State private var finding = false

    var body: some View {
        Button {
            guard !finding else { return }
            finding = true
            Task {
                if let url = await link() { await SharePresenter.present(url) }
                finding = false
            }
        } label: {
            Label(title, systemImage: "square.and.arrow.up")
        }
        .disabled(finding)
        .accessibilityIdentifier(identifier)
    }
}

/// Opens the system share sheet over whatever is on screen: a list, Now
/// Playing, or a menu that's still closing.
@MainActor
enum SharePresenter {
    static func present(_ url: URL) async {
        // A long-press menu is still closing when its button's action runs:
        // wait for it, so the sheet has somewhere to go.
        for _ in 0..<10 {
            if let top = topController(), !top.isBeingDismissed, !top.isBeingPresented {
                let sheet = UIActivityViewController(activityItems: [url], applicationActivities: nil)
                if let popover = sheet.popoverPresentationController {
                    // iPad: a popover in the middle of the window.
                    popover.sourceView = top.view
                    popover.sourceRect = CGRect(x: top.view.bounds.midX, y: top.view.bounds.midY, width: 0, height: 0)
                    popover.permittedArrowDirections = []
                }
                top.present(sheet, animated: true)
                return
            }
            try? await Task.sleep(for: .milliseconds(100))
        }
    }

    private static func topController() -> UIViewController? {
        let window = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .filter { $0.activationState == .foregroundActive }
            .flatMap(\.windows)
            .first { $0.isKeyWindow }
        var top = window?.rootViewController
        while let presented = top?.presentedViewController, !presented.isBeingDismissed {
            top = presented
        }
        return top
    }
}
