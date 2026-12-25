// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import BackgroundTasks

/// Finds episode topics while the device charges and the app isn't open.
/// iOS picks the time, typically at night, and may cut it short.
@MainActor
enum BackgroundTopics {
    /// Also in `BGTaskSchedulerPermittedIdentifiers` (project.yml).
    private static let identifier = "dk.queuecumber.topics"
    private static let soon: TimeInterval = 15 * 60
    /// Once it's through: for the episodes that have come since.
    private static let later: TimeInterval = 6 * 60 * 60

    /// Tells iOS what to run. Only before the app has finished launching.
    static func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: .main) { task in
            run(task)
        }
    }

    /// Asks for a run once the device charges, replacing an earlier request:
    /// soon while episodes are waiting for topics, later when none are.
    static func schedule(finished: Bool) {
        guard !UITestSeed.isActive, !ScreenshotSeed.isActive else { return }
        let request = BGProcessingTaskRequest(identifier: identifier)
        request.requiresExternalPower = true
        request.earliestBeginDate = Date(timeIntervalSinceNow: finished ? later : soon)
        try? BGTaskScheduler.shared.submit(request)
    }

    private static func run(_ task: BGTask) {
        let work = Task {
            let finished = await AppModel.current?.tagTopicsInBackground() ?? false
            schedule(finished: finished)
            task.setTaskCompleted(success: finished)
        }
        // Not on the main actor: iOS doesn't say where it calls this.
        task.expirationHandler = { @Sendable in work.cancel() }
    }
}
