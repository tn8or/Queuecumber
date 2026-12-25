// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage
import Synchronization

/// A group's folder on the sync server (sync-server/ in this repository),
/// with plain HTTPS. It's shown the group's access token and sealed files,
/// nothing else: no account, no device name, not even the app's version.
///
/// Small files that are new since the last list come along with it, so a
/// sync is usually one request; the library remembers how far that was. One
/// instance per sync.
public final class ServerFolder: RemoteFolder {
    public static let address = URL(string: "https://sync.queuecumber.dk")!
    private static let cursorKey = GroupSync.prefix + "cursor"

    private struct Listing: Decodable {
        struct File: Decodable {
            var name: String
            var data: Data?
        }

        var cursor: Int64
        var files: [File]
    }

    private let files: URL
    private let token: String
    private let library: Library
    private let session: URLSession
    private let contents = Mutex<[String: Data]>([:])

    /// No cookies or cache, and no redirects: the token is for this server alone.
    static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        configuration.timeoutIntervalForRequest = 60
        return URLSession(configuration: configuration, delegate: NoRedirects(), delegateQueue: nil)
    }()

    public convenience init(secret: SyncSecret, library: Library) {
        self.init(secret: secret, library: library, address: Self.address, session: Self.session)
    }

    init(secret: SyncSecret, library: Library, address: URL, session: URLSession) {
        self.files = address.appending(path: "v1/files")
        self.token = secret.accessToken
        self.library = library
        self.session = session
    }

    public func list() async throws -> [String] {
        let after = try library.syncValue(Self.cursorKey).map { String(decoding: $0, as: UTF8.self) } ?? "0"
        let data = try await call("GET", files.appending(queryItems: [URLQueryItem(name: "after", value: after)]))
        let listing = try JSONDecoder().decode(Listing.self, from: data)
        contents.withLock { contents in
            for file in listing.files { contents[file.name] = file.data }
        }
        // A file that isn't read after all is asked for by name next time.
        try library.setSyncValue(Data(String(listing.cursor).utf8), for: Self.cursorKey)
        return listing.files.map(\.name)
    }

    public func read(_ name: String) async throws -> Data {
        if let data = contents.withLock({ $0[name] }) { return data }
        do {
            return try await call("GET", files.appending(path: name))
        } catch GroupSyncError.server(status: 404) {
            throw GroupSyncError.fileMissing(name)
        }
    }

    public func create(_ name: String, _ data: Data) async throws {
        _ = try await call("PUT", files.appending(path: name), body: data)
    }

    public func delete(_ name: String) async throws {
        _ = try await call("DELETE", files.appending(path: name))
    }

    public func deleteEverything() async throws {
        _ = try await call("DELETE", files)
    }

    private func call(_ method: String, _ url: URL, body: Data? = nil) async throws -> Data {
        try await session.syncServerCall(method, url, token: token, body: body)
    }
}

extension URLSession {
    /// One request to the sync server: its answer, or a `GroupSyncError`.
    func syncServerCall(_ method: String, _ url: URL, token: String? = nil, body: Data? = nil) async throws -> Data {
        var request = URLRequest(url: url)
        request.httpMethod = method
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        // The system's own names the app's build and the iOS version.
        request.setValue("Queuecumber", forHTTPHeaderField: "User-Agent")
        if let body {
            request.httpBody = body
            request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        }
        let (data, response) = try await data(for: request)
        switch (response as? HTTPURLResponse)?.statusCode ?? 0 {
        case 200...299: return data
        case 410: throw GroupSyncError.removed
        case 507: throw GroupSyncError.full
        case let status: throw GroupSyncError.server(status: status)
        }
    }
}

private final class NoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest
    ) async -> URLRequest? {
        nil
    }
}
