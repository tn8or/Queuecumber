// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import AVKit
import SwiftUI

/// The video picture, via AVPlayerViewController: it keeps the picture
/// fitted to its frame through rotations (SwiftUI's VideoPlayer didn't),
/// and it's what Picture in Picture builds on.
struct VideoSurface: UIViewControllerRepresentable {
    let player: AVPlayer
    /// The system's own controls. Off on Apple TV, where the app's Now
    /// Playing handles the remote, so its state stays in step.
    var showsControls = true

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let controller = AVPlayerViewController()
        controller.player = player
        controller.videoGravity = .resizeAspect
        controller.showsPlaybackControls = showsControls
        #if os(iOS)
        // The app's own Now Playing info stays in charge of the lock screen.
        controller.updatesNowPlayingInfoCenter = false
        #endif
        return controller
    }

    func updateUIViewController(_ controller: AVPlayerViewController, context: Context) {
        if controller.player !== player { controller.player = player }
    }
}
