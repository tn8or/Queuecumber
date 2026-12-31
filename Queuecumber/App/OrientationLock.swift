// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Intents
import UIKit

/// On iPhone the app is portrait, except while the player shows a video:
/// then the phone may turn to landscape for a full-screen picture. On iPad
/// every orientation is allowed all the time.
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate {
    fileprivate static var allowed: UIInterfaceOrientationMask =
        OrientationLock.isPhone ? .portrait : .all

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        BackgroundTopics.register()
        return true
    }

    func application(
        _ application: UIApplication,
        supportedInterfaceOrientationsFor window: UIWindow?
    ) -> UIInterfaceOrientationMask {
        Self.allowed
    }

    /// Siri's "Play podcasts" requests, handled here in the app.
    func application(_ application: UIApplication, handlerFor intent: INIntent) -> Any? {
        intent is INPlayMediaIntent ? PlayMediaHandler() : nil
    }
}

@MainActor
enum OrientationLock {
    /// iPhone (iPhone Duo included): the only devices that lock to portrait.
    static var isPhone: Bool { UIDevice.current.userInterfaceIdiom == .phone }

    /// Allows landscape (a video is on screen) or goes back to portrait.
    /// Does nothing on iPad, which turns freely.
    static func allowLandscape(_ allow: Bool) {
        guard isPhone else { return }
        let mask: UIInterfaceOrientationMask = allow ? .allButUpsideDown : .portrait
        guard AppDelegate.allowed != mask else { return }
        AppDelegate.allowed = mask
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            for window in scene.windows {
                var controller = window.rootViewController
                while let current = controller {
                    current.setNeedsUpdateOfSupportedInterfaceOrientations()
                    controller = current.presentedViewController
                }
            }
            if !allow {
                // Turn back to portrait straight away, not at the next rotation.
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait))
            }
        }
    }
}
