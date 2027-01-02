// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import CarPlay
import Queue
import Storage
import UIKit

/// The tabs of the car's tab bar, in order.
enum CarPlayTab: CaseIterable {
    case upNext, topics, latest, library

    var title: String {
        switch self {
        case .upNext: String(localized: "Up Next")
        case .topics: String(localized: "Topics")
        case .latest: String(localized: "Latest")
        case .library: String(localized: "Library")
        }
    }

    var systemImage: String {
        switch self {
        case .upNext: "list.bullet"
        case .topics: "tag"
        case .latest: "clock"
        case .library: "square.stack"
        }
    }

    var emptyTitle: String {
        switch self {
        case .upNext: String(localized: "Nothing in Up Next")
        case .topics: String(localized: "No topics yet")
        case .latest: String(localized: "No episodes yet")
        case .library: String(localized: "Add series on your iPhone")
        }
    }

    /// The line under a Topics row: the series, and the liked topic that
    /// put the episode there.
    static func topicDetail(show: String, topic: String?) -> String {
        guard let topic, !topic.isEmpty else { return show }
        return "\(show) · \(topic)"
    }

    /// The line under a Latest or series row: the series, then how old
    /// the episode is, short ("Genstart · 3 t"), so a cut-off line loses
    /// the age, not the series.
    static func ageDetail(show: String, publishedAt: Date?, now: Date = Date(), calendar: Calendar = .autoupdatingCurrent) -> String {
        guard let publishedAt, let age = shortAge(since: publishedAt, now: now, calendar: calendar) else { return show }
        return show.isEmpty ? age : "\(show) · \(age)"
    }

    /// "45 min", "3 t", "2 d", "3 u": the largest whole unit, abbreviated
    /// in the user's language. Nothing for a date in the future.
    static func shortAge(since date: Date, now: Date, calendar: Calendar) -> String? {
        guard date <= now else { return nil }
        let formatter = DateComponentsFormatter()
        formatter.calendar = calendar
        formatter.unitsStyle = .abbreviated
        formatter.maximumUnitCount = 1
        formatter.allowedUnits = [.minute, .hour, .day, .weekOfMonth, .month, .year]
        // Under a minute reads as one minute rather than "0 min".
        let from = min(date, now.addingTimeInterval(-60))
        return formatter.string(from: from, to: now)
    }
}

/// The custom buttons on the car's Now Playing screen, next to the speed.
enum CarPlayPlayerButton: CaseIterable {
    /// Opens the playing episode's series, to pick another episode.
    case series
    /// "Skip This Episode": on to the next one, as on the phone.
    case skip

    var systemImage: String {
        switch self {
        case .series: "square.stack"
        case .skip: "forward"
        }
    }
}

/// Queuecumber in the car: Up Next, Topics, Latest and the shows, as CarPlay list
/// templates, and the system Now Playing screen. It drives the same
/// AppModel as the phone, so the queue, positions and history are shared.
@MainActor
final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var interfaceController: CPInterfaceController?
    private var upNext = CPListTemplate(title: CarPlayTab.upNext.title, sections: [])
    private var topics = CPListTemplate(title: CarPlayTab.topics.title, sections: [])
    private var latest = CPListTemplate(title: CarPlayTab.latest.title, sections: [])
    private var library = CPListTemplate(title: CarPlayTab.library.title, sections: [])

    private func template(_ tab: CarPlayTab) -> CPListTemplate {
        switch tab {
        case .upNext: upNext
        case .topics: topics
        case .latest: latest
        case .library: library
        }
    }
    private var watching = false

    private var model: AppModel? { AppModel.current }

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didConnect interfaceController: CPInterfaceController
    ) {
        self.interfaceController = interfaceController
        for tab in CarPlayTab.allCases {
            template(tab).tabImage = UIImage(systemName: tab.systemImage)
            template(tab).emptyViewTitleVariants = [tab.emptyTitle]
        }

        let tabs = CPTabBarTemplate(templates: CarPlayTab.allCases.map(template))
        interfaceController.setRootTemplate(tabs, animated: false, completion: nil)
        configureNowPlaying()
        model?.carPlayConnected = true
        reload()
        watchModel()
    }

    func templateApplicationScene(
        _ templateApplicationScene: CPTemplateApplicationScene,
        didDisconnectInterfaceController interfaceController: CPInterfaceController
    ) {
        self.interfaceController = nil
        watching = false
        model?.carPlayConnected = false
    }

    // MARK: Lists

    private func reload() {
        guard let model else { return }
        upNext.updateSections([CPListSection(items: items(for: Array(model.queue.prefix(limit))))])
        topics.updateSections([CPListSection(items: topicItems(Array(model.topicPicks.prefix(limit))))])
        latest.updateSections([CPListSection(items: items(for: Array(model.latestEpisodes().prefix(limit)), showAge: true))])
        library.updateSections([CPListSection(items: model.subscriptions().prefix(limit).map(showItem))])
        let playing = model.playback.current != nil
        for button in playerButtons.values { button.isEnabled = playing }
    }

    /// CarPlay caps how many rows a list may hold.
    private var limit: Int { max(1, min(CPListTemplate.maximumItemCount, 100)) }

    /// - Parameter showAge: put the episode's age after the series.
    private func items(for episodes: [Episode], showAge: Bool = false) -> [CPListItem] {
        guard let model else { return [] }
        let now = Date()
        return episodes.map { episode in
            let show = model.showTitle(episode.podcastKey)
            let item = CPListItem(
                text: episode.title,
                detailText: showAge ? CarPlayTab.ageDetail(show: show, publishedAt: episode.publishedAt, now: now) : show,
                image: artwork(model.artworkURL(for: episode))
            )
            item.isPlaying = model.playback.current?.key == episode.key
            item.handler = { [weak self] _, completion in
                self?.play(episode.key)
                completion()
            }
            return item
        }
    }

    /// The phone's Topics list: each row says which liked topic put it
    /// there. Playing one counts as picking it over the queue, as on the
    /// phone.
    private func topicItems(_ picks: [ListPick]) -> [CPListItem] {
        guard let model else { return [] }
        return model.rows(for: picks).map { row in
            let episode = row.episode
            let show = model.showTitle(episode.podcastKey)
            let item = CPListItem(
                text: episode.title,
                detailText: CarPlayTab.topicDetail(show: show, topic: row.pick.topic),
                image: artwork(model.artworkURL(for: episode))
            )
            item.isPlaying = model.playback.current?.key == episode.key
            item.handler = { [weak self] _, completion in
                self?.play(episode.key)
                completion()
            }
            return item
        }
    }

    private func showItem(_ show: Podcast) -> CPListItem {
        let item = CPListItem(text: show.title, detailText: show.author, image: artwork(show.artworkURL))
        item.accessoryType = .disclosureIndicator
        item.handler = { [weak self] _, completion in
            self?.openShow(show)
            completion()
        }
        return item
    }

    private func openShow(_ show: Podcast) {
        guard let model else { return }
        let episodes = Array(model.episodes(of: show.key).prefix(limit))
        let list = CPListTemplate(title: show.title, sections: [CPListSection(items: items(for: episodes, showAge: true))])
        interfaceController?.pushTemplate(list, animated: true, completion: nil)
    }

    /// Artwork already on the device; nothing is fetched for the car list.
    private func artwork(_ url: URL?) -> UIImage? {
        guard let url, let file = model?.artwork.cachedFile(for: url) else {
            return UIImage(systemName: "waveform")
        }
        return UIImage(contentsOfFile: file.path)
    }

    private func play(_ episodeKey: String) {
        model?.play(episodeKey, from: .carPlay)
        showNowPlaying()
    }

    // MARK: Now Playing

    func configureNowPlaying() {
        let nowPlaying = CPNowPlayingTemplate.shared
        nowPlaying.isUpNextButtonEnabled = true
        nowPlaying.upNextTitle = String(localized: "Up Next")
        // The series' name, which opens the series as the series button
        // does. Works only on an album title: see NowPlayingCenter.seriesInfo.
        nowPlaying.isAlbumArtistButtonEnabled = true
        nowPlaying.add(self)
        let rate = CPNowPlayingPlaybackRateButton { [weak self] _ in
            self?.cycleSpeed()
        }
        playerButtons = Dictionary(uniqueKeysWithValues: CarPlayPlayerButton.allCases.map { kind in
            let image = UIImage(systemName: kind.systemImage) ?? UIImage()
            let button = CPNowPlayingImageButton(image: image) { [weak self] _ in
                self?.tapped(kind)
            }
            return (kind, button)
        })
        let custom = CarPlayPlayerButton.allCases.compactMap { playerButtons[$0] }
        nowPlaying.updateNowPlayingButtons([rate] + custom)
    }

    private var playerButtons: [CarPlayPlayerButton: CPNowPlayingImageButton] = [:]

    private func tapped(_ button: CarPlayPlayerButton) {
        guard let model, let current = model.playback.current else { return }
        switch button {
        case .series:
            guard let show = model.podcast(current.podcastKey) else { return }
            openShow(show)
        case .skip:
            model.skipEpisode(current.key, from: .carPlay)
        }
    }

    /// Shows Now Playing: back to it when it is already under a series
    /// opened from it (CarPlay refuses a template twice in the stack),
    /// otherwise on top.
    private func showNowPlaying() {
        guard let interfaceController else { return }
        let nowPlaying = CPNowPlayingTemplate.shared
        if interfaceController.topTemplate === nowPlaying { return }
        if interfaceController.templates.contains(where: { $0 === nowPlaying }) {
            interfaceController.pop(to: nowPlaying, animated: true, completion: nil)
        } else {
            interfaceController.pushTemplate(nowPlaying, animated: true, completion: nil)
        }
    }

    /// The rate button steps through the player's speeds.
    private func cycleSpeed() {
        guard let model else { return }
        let speeds = NowPlayingView.speeds
        let current = model.playback.speed
        let next = speeds.first { $0 > current + 0.01 } ?? speeds[0]
        model.setSpeed(next)
    }

    // MARK: Keeping up with the phone

    /// Rebuilds the lists whenever the library or the playing episode
    /// changes.
    private func watchModel() {
        guard !watching else { return }
        watching = true
        observe()
    }

    private func observe() {
        guard watching, let model else { return }
        withObservationTracking {
            _ = model.revision
            _ = model.queue
            _ = model.topicPicks
            _ = model.playback.current
        } onChange: { [weak self] in
            Task { @MainActor in
                guard let self, self.watching else { return }
                self.reload()
                self.observe()
            }
        }
    }
}

extension CarPlaySceneDelegate: CPNowPlayingTemplateObserver {
    nonisolated func nowPlayingTemplateUpNextButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        Task { @MainActor in
            self.interfaceController?.popToRootTemplate(animated: true, completion: nil)
        }
    }

    nonisolated func nowPlayingTemplateAlbumArtistButtonTapped(_ nowPlayingTemplate: CPNowPlayingTemplate) {
        Task { @MainActor in
            self.tapped(.series)
        }
    }
}
