// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Feeds
import Search
import SwiftUI
import UniformTypeIdentifiers

/// Adds shows by searching for them, or by feed address, including private
/// (paid) feeds. Several addresses can be pasted at once, or imported from
/// an OPML file exported by another podcast app, or handed over by the
/// Apple Podcasts Shortcut (`initialImport`). `initialSearch` starts a
/// search for a topic.
///
/// A search is sent only when the user submits it, not while typing, and
/// only to the provider chosen on the Profile tab. Results show no artwork, so
/// searching contacts nobody but that provider. Tapping a result opens
/// `SearchResultView`, which fetches that series' own feed.
struct AddShowView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    /// Addresses to subscribe to as soon as the sheet opens.
    var initialImport: [String]?
    /// Words to search for as soon as the sheet opens (a topic from the
    /// Profile tab: the user tapped to search for it).
    var initialSearch: String?
    @State private var startedInitialImport = false
    @State private var startedInitialSearch = false
    @State private var shortcutImport = ShortcutImport.shared
    @State private var showingAppleImport = false
    @State private var text = ""
    @State private var adding = false
    @State private var importing = false
    @State private var result: String?
    @State private var query = ""
    @State private var searchResults: [SearchResult]?
    @State private var searching = false
    @State private var searchMessage: String?
    @State private var searchTask: Task<Void, Never>?
    /// Results being subscribed to, by id.
    @State private var subscribing: Set<String> = []
    /// The result whose details are open.
    @State private var details: SearchResult?
    @FocusState private var editing: Bool

    private var addresses: [String] { FeedListImport.addresses(in: text) }

    var body: some View {
        NavigationStack {
            Form {
                if searching || searchResults != nil || searchMessage != nil {
                    searchSection
                }

                // Messages first, so the keyboard can't hide them.
                if let result {
                    Section { Text(result) }
                }
                if let problem = model.problem {
                    Section {
                        Text(problem).foregroundStyle(.red)
                    }
                }

                Section {
                    TextField("Feed address", text: $text, axis: .vertical)
                        .focused($editing)
                        .keyboardType(.URL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .lineLimit(1...8)
                        .accessibilityIdentifier("addShow.address")
                } footer: {
                    Text("Paste the RSS feed address of a series, or several at once. Paid series from services like Patreon or Supporting Cast give you a private address; it stays on your own devices, and sync encrypts it.")
                }

                Section {
                    Button {
                        showingAppleImport = true
                    } label: {
                        Label("Import from Apple Podcasts", systemImage: "apple.podcasts.pages")
                    }
                    .accessibilityIdentifier("addShow.appleImport")
                    Button("Import OPML File…", systemImage: "square.and.arrow.down") { importing = true }
                } footer: {
                    Text("Apple Podcasts has no export, so a Shortcut brings your series over. Most other podcast apps can export your subscriptions as an OPML file.")
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: Text("Search for series"))
            .onSubmit(of: .search) { runSearch() }
            .onChange(of: query) {
                if query.isEmpty { clearSearch() }
            }
            .navigationTitle("Add Series")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(addresses.count > 1 ? "Add \(addresses.count)" : "Add") { add() }
                        .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || adding)
                }
            }
            .overlay { if adding { ProgressView() } }
            .task {
                guard let initialSearch, !startedInitialSearch else { return }
                startedInitialSearch = true
                query = initialSearch
                runSearch()
            }
            .task {
                guard let initialImport, !startedInitialImport else { return }
                startedInitialImport = true
                addMany(initialImport)
            }
            .navigationDestination(isPresented: $showingAppleImport) { AppleImportView() }
            .sheet(item: $details) { found in
                SearchResultView(result: found)
                    .presentationDetents([.medium, .large])
            }
            // The Shortcut ran while this sheet was open: import here, as
            // another sheet can't open on top of this one. Back to the top
            // first, so the progress shows.
            .onChange(of: shortcutImport.pending) {
                guard initialImport == nil, let found = shortcutImport.pending, !adding else { return }
                shortcutImport.pending = nil
                showingAppleImport = false
                addMany(found)
            }
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [UTType(filenameExtension: "opml") ?? .xml, .xml, .plainText]
            ) { picked in
                if case let .success(url) = picked { importFile(url) }
            }
        }
        // On the stack, not its root: pushing the Apple Podcasts screen
        // covers the root and would count the sheet as closed.
        .onAppear { if initialImport == nil { shortcutImport.openAddSheets += 1 } }
        .onDisappear { if initialImport == nil { shortcutImport.openAddSheets -= 1 } }
    }

    // MARK: Search

    private var searchSection: some View {
        let subscribed = Set(model.subscriptions().map(\.key))
        return Section {
            if searching {
                HStack(spacing: 12) {
                    ProgressView()
                    Text("Searching…").foregroundStyle(.secondary)
                }
            } else if let searchMessage {
                Text(searchMessage).foregroundStyle(.secondary)
            } else if searchResults?.isEmpty == true {
                Text("No series found.").foregroundStyle(.secondary)
            }
            if !searching {
                ForEach(searchResults ?? []) { found in
                    resultRow(found, subscribed: subscribed.contains(Self.podcastKey(of: found)))
                }
            }
        } header: {
            Text("Search Results")
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                Text("Only your search words are sent, to \(model.searchProvider.name). You can change where on the Profile tab.")
                Text("Opening a series fetches its feed and artwork from its publisher, as subscribing does.")
            }
        }
    }

    private func resultRow(_ found: SearchResult, subscribed: Bool) -> some View {
        HStack(spacing: 12) {
            Button {
                details = found
            } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(found.title)
                        .lineLimit(2)
                    if let author = found.author {
                        Text(author)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Shows more about this series")
            .accessibilityIdentifier("search.details")
            if subscribed {
                Image(systemName: "checkmark.circle.fill")
                    .font(.title2)
                    .foregroundStyle(.tint)
                    .accessibilityLabel("Subscribed")
            } else if subscribing.contains(found.id) {
                ProgressView()
            } else {
                Button("Subscribe to \(found.title)", systemImage: "plus.circle") { subscribe(found) }
                    .labelStyle(.iconOnly)
                    .font(.title2)
                    .buttonStyle(.borderless)
                    .accessibilityIdentifier("search.subscribe")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("search.result")
    }

    /// The key the show would get in the library, to tell if it's already there.
    private static func podcastKey(of found: SearchResult) -> String {
        guard let url = try? FeedURL.normalise(found.feedURL.absoluteString) else { return "" }
        return Keys.podcastKey(feedURL: url)
    }

    private func runSearch() {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return }
        let provider = model.searchProvider
        searchTask?.cancel()
        guard model.search.supports(provider) else {
            searchResults = nil
            searching = false
            searchMessage = Self.notAvailable(provider)
            return
        }
        searchMessage = nil
        searching = true
        searchTask = Task {
            do {
                let found = try await model.search.search(term, with: provider)
                guard !Task.isCancelled else { return }
                searchResults = found
            } catch {
                guard !Task.isCancelled else { return }
                searchResults = nil
                searchMessage = Self.describe(error, provider: provider)
            }
            searching = false
        }
    }

    private func clearSearch() {
        searchTask?.cancel()
        searchTask = nil
        searching = false
        searchResults = nil
        searchMessage = nil
    }

    private func subscribe(_ found: SearchResult) {
        subscribing.insert(found.id)
        Task {
            model.problem = nil
            _ = await model.subscribe(to: found.feedURL.absoluteString)
            subscribing.remove(found.id)
        }
    }

    private static func notAvailable(_ provider: SearchProvider) -> String {
        String(localized: "Searching \(provider.name) isn't available in this build. Choose another provider on the Profile tab, or paste a feed address below.")
    }

    private static func describe(_ error: any Error, provider: SearchProvider) -> String {
        switch error as? SearchError {
        case .notConfigured:
            return notAvailable(provider)
        case let .network(code) where code == URLError.Code.notConnectedToInternet.rawValue:
            return String(localized: "You're offline. Search needs a connection.")
        case .network:
            return String(localized: "Couldn't reach \(provider.name). Try again in a moment.")
        default:
            return String(localized: "\(provider.name) couldn't search right now. Try again later.")
        }
    }

    // MARK: Adding by address

    private func add() {
        editing = false
        let found = addresses
        if found.count > 1 {
            addMany(found)
            return
        }
        // One address found in the text (with a label, quotes or brackets
        // around it): use just that. Otherwise try the text as it is, so an
        // unusable one gets the usual explanation.
        let address = found.first ?? text.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            adding = true
            model.problem = nil
            let added = await model.subscribe(to: address)
            adding = false
            if added && model.problem == nil { dismiss() }
        }
    }

    private func importFile(_ url: URL) {
        let accessing = url.startAccessingSecurityScopedResource()
        defer { if accessing { url.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: url) else {
            result = String(localized: "Couldn't read that file.")
            return
        }
        let found = FeedListImport.addresses(in: data)
        if found.isEmpty {
            result = String(localized: "No feed addresses in that file.")
        } else {
            addMany(found)
        }
    }

    private func addMany(_ found: [String]) {
        editing = false
        Task {
            adding = true
            model.problem = nil
            result = String(localized: "Adding \(found.count) series…")
            let outcome = await model.subscribeAll(found)
            adding = false
            if outcome.added > 0 {
                // Done: what didn't work is shown in the banner on Up Next.
                if outcome.failed > 0 && model.problem == nil {
                    model.problem = String(localized: "Added \(outcome.added) series. \(outcome.failed) couldn't be added or fetched yet; added ones are tried again on the next refresh.")
                }
                dismiss()
            } else {
                result = String(localized: "None of the \(found.count) series could be added.")
            }
        }
    }
}
