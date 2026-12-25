// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

import Foundation
import Storage
import Synchronization
import Testing
@testable import Sync

/// Answers the requests `ServerFolder` makes, without a server.
private final class FakeServer: URLProtocol {
    static let answers = Mutex<[String: @Sendable (URLRequest) -> (Int, String)]>([:])
    static let requests = Mutex<[String: [URLRequest]]>([:])

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        let host = request.url!.host()!
        Self.requests.withLock { $0[host, default: []].append(request) }
        let (status, body) = Self.answers.withLock { $0[host]! }(request)
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

struct ServerFolderTests {
    private let host = UUID().uuidString.lowercased() + ".example"
    private let secret = SyncSecret.random()

    private func folder(_ library: Library, answer: @escaping @Sendable (URLRequest) -> (Int, String)) -> ServerFolder {
        FakeServer.answers.withLock { $0[host] = answer }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [FakeServer.self]
        return ServerFolder(secret: secret, library: library, address: URL(string: "https://\(host)")!, session: URLSession(configuration: configuration))
    }

    private var requests: [String] {
        FakeServer.requests.withLock { $0[host] ?? [] }.map { "\($0.httpMethod!) \($0.url!.path())" + ($0.url!.query().map { "?" + $0 } ?? "") }
    }

    @Test func whatCameWithTheListIsntAskedForAgain() async throws {
        let library = try Library.inMemory()
        let answer: @Sendable (URLRequest) -> (Int, String) = { request in
            request.url!.path().hasSuffix("files")
                ? (200, #"{"cursor":12,"files":[{"name":"k-1.qcsync","size":2,"data":"aGk="},{"name":"s-1.qcsync","size":90000}]}"#) : (200, "big")
        }
        let folder = folder(library, answer: answer)
        #expect(try await folder.list() == ["k-1.qcsync", "s-1.qcsync"])
        #expect(try await folder.read("k-1.qcsync") == Data("hi".utf8))
        #expect(try await folder.read("s-1.qcsync") == Data("big".utf8))
        // The next sync only gets what's new.
        _ = try await self.folder(library, answer: answer).list()
        #expect(requests == ["GET /v1/files?after=0", "GET /v1/files/s-1.qcsync", "GET /v1/files?after=12"])
    }

    @Test func theServerIsShownTheTokenAndNothingAboutTheDevice() async throws {
        let folder = folder(try Library.inMemory()) { _ in (201, "") }
        try await folder.create("k-1.qcsync", Data("sealed".utf8))
        try await folder.delete("k-1.qcsync")
        try await folder.deleteEverything()
        #expect(requests == ["PUT /v1/files/k-1.qcsync", "DELETE /v1/files/k-1.qcsync", "DELETE /v1/files"])
        for request in FakeServer.requests.withLock({ $0[host]! }) {
            #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(secret.accessToken)")
            #expect(request.value(forHTTPHeaderField: "User-Agent") == "Queuecumber")
        }
    }

    @Test(arguments: [
        (404, GroupSyncError.fileMissing("c-1.qcsync")), (410, .removed), (507, .full), (429, .server(status: 429)), (500, .server(status: 500)),
    ])
    func errorsAreToldApart(status: Int, error: GroupSyncError) async throws {
        let folder = folder(try Library.inMemory()) { _ in (status, "{}") }
        await #expect(throws: error) { try await folder.read("c-1.qcsync") }
    }

    @Test func aPairingShowsTheServerNoToken() async throws {
        FakeServer.answers.withLock { answers in
            answers[host] = { $0.httpMethod == "PUT" ? (201, "") : $0.url!.path().hasSuffix("none") ? (404, "{}") : (200, "sealed") }
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [FakeServer.self]
        let server = SyncServerPairings(address: URL(string: "https://\(host)")!, session: URLSession(configuration: configuration))
        try await server.leave(Data("sealed".utf8), for: "ab12")
        #expect(try await server.message(for: "ab12") == Data("sealed".utf8))
        #expect(try await server.message(for: "none") == nil)
        #expect(requests == ["PUT /v1/pairings/ab12", "GET /v1/pairings/ab12", "GET /v1/pairings/none"])
        for request in FakeServer.requests.withLock({ $0[host]! }) {
            #expect(request.value(forHTTPHeaderField: "Authorization") == nil)
            #expect(request.value(forHTTPHeaderField: "User-Agent") == "Queuecumber")
        }
    }
}
