import Foundation
import MarqueeCore
import Synchronization
import Testing

@testable import MarqueeBridge

/// The Seerr calls (DESIGN §8.8): what Kotlin reads for Discover, search, a title page and My Requests, and the
/// sign-in cookie a Plex profile's first call hands back.
@Suite struct SeerrCallsTests {
    /// Serves one film, its request once one is sent, and below those the files of `core/UITests/FakePlex/seerr`.
    private final class Fixtures: PlexTransport, Sendable {
        private let requested = Mutex(false)
        private let cookies: Bool
        let sent = Mutex<[PlexRequest]>([])

        init(cookies: Bool = false) {
            self.cookies = cookies
        }

        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            sent.withLock { $0.append(request) }
            let path = request.url.path
            let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appending(path: "../../../core/UITests/FakePlex/seerr")
            if let answer = film(request.method, path) {
                return PlexHTTPResponse(status: 200, body: try JSONSerialization.data(withJSONObject: answer))
            }
            var candidates = ["\(path).json"]
            // Signing in answers with the user, as `auth/me` does.
            if path == "/api/v1/auth/plex" { candidates.append("/api/v1/auth/me.json") }
            var headers: [String: String] = [:]
            if cookies, path == "/api/v1/auth/plex" { headers["Set-Cookie"] = "connect.sid=s%3Aabc; Path=/; HttpOnly" }
            for name in candidates {
                if let data = try? Data(contentsOf: root.appending(path: name)) {
                    return PlexHTTPResponse(status: 200, body: data, headers: headers)
                }
            }
            return PlexHTTPResponse(status: 404, body: Data(#"{"message":"missing"}"#.utf8))
        }

        private func film(_ method: HTTPMethod, _ path: String) -> [String: Any]? {
            if method == .post, path == "/api/v1/request" { requested.withLock { $0 = true } }
            let order: [String: Any] = ["id": 502, "status": 1, "type": "movie", "is4k": false, "media": ["tmdbId": 9101, "mediaType": "movie", "status": 2]]
            var film: [String: Any] = ["id": 9101, "mediaType": "movie", "title": "Wing It!", "releaseDate": "2023-09-20", "posterPath": "/9101.jpg", "voteCount": 900]
            let isRequested = requested.withLock { $0 }
            if isRequested { film["mediaInfo"] = ["status": 2, "requests": [order]] }
            func list(_ results: [[String: Any]]) -> [String: Any] {
                ["page": 1, "totalPages": 1, "totalResults": results.count, "results": results, "pageInfo": ["page": 1, "pages": 1, "results": results.count]]
            }
            return switch (method, path) {
            case (.get, "/api/v1/search"): list([film])
            case (.get, "/api/v1/movie/9101"): film
            case (.get, "/api/v1/request"): list(isRequested ? [order] : [])
            case (.post, "/api/v1/request"): order
            default: nil
            }
        }
    }

    private static let key = String(repeating: "k", count: 40)

    private func link(key: String? = key, session: String? = nil) -> [String: Any] {
        var link: [String: Any] = ["address": "http://seerr.local:5055"]
        if let key { link["apiKey"] = key } else { link["plexToken"] = "plex-token" }
        if let session { link["session"] = session }
        return link
    }

    private func call(_ method: String, _ params: [String: Any] = [:], link: [String: Any]? = nil, on transport: Fixtures, clients: SeerrClients = SeerrClients()) async throws -> [String: Any] {
        let payload = try JSONSerialization.data(withJSONObject: (link ?? self.link()).merging(params) { $1 })
        let data = try await SeerrCalls.handle(method, payload, through: transport, clients: clients)
        let reply = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
        return try #require(reply["ok"] as? [String: Any])
    }

    /// What a title's page is read with; it asks neither Plex nor plex.tv.
    private func services(_ transport: Fixtures, _ clients: SeerrClients) -> DiscoverServices {
        DiscoverServices(
            library: { _ in throw URLError(.badURL) }, account: { _ in throw URLError(.badURL) },
            transport: transport, clients: clients, lists: MDBListClients(), histories: WatchHistories()
        )
    }

    @Test func parseNamesWhatIsWrongWithAnAddress() async throws {
        let transport = Fixtures()
        func problem(_ address: String, _ key: String? = nil) async throws -> String? {
            var params: [String: Any] = ["address": address]
            params["apiKey"] = key
            let payload = try JSONSerialization.data(withJSONObject: params)
            let data = try await SeerrCalls.handle("seerr.parse", payload, through: transport, clients: SeerrClients())
            return ((try JSONSerialization.jsonObject(with: data) as? [String: Any])?["ok"] as? [String: Any])?["problem"] as? String
        }
        #expect(try await problem("seerr.local") == "scheme")
        #expect(try await problem("https://") == "host")
        #expect(try await problem("http://requests.example.com") == "plaintext")
        #expect(try await problem("http://seerr.local:5055", "short") == "key")
        #expect(try await problem("http://seerr.local:5055", Self.key) == nil)
        #expect(try await problem("https://requests.example.com") == nil)
    }

    @Test func theCatalogueListsTheDiscoverRowsInOrder() async throws {
        let payload = Data("{}".utf8)
        let data = try await SeerrCalls.handle("seerr.catalogue", payload, through: Fixtures(), clients: SeerrClients())
        let ok = try #require((try JSONSerialization.jsonObject(with: data) as? [String: Any])?["ok"] as? [String: Any])
        let rows = try #require(ok["rows"] as? [[String: Any]])
        #expect(rows.map { $0["id"] as? String } == [
            "trending", "popularMovies", "genres.movie", "upcomingMovies", "popularSeries", "genres.tv", "upcomingSeries",
        ])
        #expect(rows[0]["title"] as? String == "Trending")
        #expect(rows[0]["filter"] == nil)
        #expect((rows[3]["filter"] as? [String: Any])?["upcoming"] as? Bool == true)
    }

    @Test func aKeySignsInAndASearchFindsRequestableTitles() async throws {
        let transport = Fixtures()
        let clients = SeerrClients()
        let user = try await call("seerr.signIn", on: transport, clients: clients)
        #expect((user["value"] as? [String: Any])?["name"] as? String == "Jordan")
        #expect(user["session"] == nil)
        let found = try await call("seerr.search", ["text": "Wing"], on: transport, clients: clients)
        let titles = try #require(found["value"] as? [[String: Any]])
        #expect(titles.first?["id"] as? String == "movie/9101")
        #expect(titles.first?["badge"] == nil)
        #expect(transport.sent.withLock { $0.allSatisfy { $0.headers["X-Api-Key"] == Self.key } })
    }

    @Test func aRequestFlipsTheTitleToPendingAndShowsInMyRequests() async throws {
        let transport = Fixtures()
        let clients = SeerrClients()
        func page() async throws -> [String: Any]? {
            let payload = try JSONSerialization.data(withJSONObject: ["kind": "movie", "tmdbID": 9101, "seerr": link()])
            let data = try await DiscoverCalls.handle("discover.title", payload, using: services(transport, clients))
            let reply = (try JSONSerialization.jsonObject(with: data) as? [String: Any])?["ok"] as? [String: Any]
            return (reply?["value"] as? [String: Any])?["page"] as? [String: Any]
        }
        let before = try #require(try await page())
        #expect(before["canRequest"] as? Bool == true)
        #expect(before["status"] == nil)
        _ = try await call("seerr.request", ["kind": "movie", "tmdbID": 9101, "is4K": false], on: transport, clients: clients)
        let after = try #require(try await page())
        #expect(((after["status"] as? [String: Any])?["badge"] as? [String: Any])?["name"] as? String == "pending")
        #expect(after["canRequest"] as? Bool == false)
        let mine = try #require(try await call("seerr.requests", on: transport, clients: clients)["value"] as? [[String: Any]])
        #expect(mine.map { $0["id"] as? Int } == [502])
    }

    @Test func aPlexProfileSignsInOnceAndHandsBackItsCookie() async throws {
        let transport = Fixtures(cookies: true)
        let clients = SeerrClients()
        let first = try await call("seerr.signIn", link: link(key: nil), on: transport, clients: clients)
        #expect(first["session"] as? String == "connect.sid=s%3Aabc")
        let second = try await call("seerr.me", link: link(key: nil), on: transport, clients: clients)
        #expect(second["session"] == nil)
        #expect(transport.sent.withLock { $0.filter { $0.url.path == "/api/v1/auth/plex" }.count } == 1)
    }

    @Test func aKeptCookieIsSentWithoutSigningIn() async throws {
        let transport = Fixtures(cookies: true)
        _ = try await call("seerr.me", link: link(key: nil, session: "connect.sid=kept"), on: transport)
        #expect(transport.sent.withLock { $0.allSatisfy { $0.url.path != "/api/v1/auth/plex" && $0.headers["Cookie"] == "connect.sid=kept" } })
    }

    @Test func aRefusalReachesKotlinAsItsSeerrFailure() async throws {
        let payload = try JSONSerialization.data(withJSONObject: ["kind": "movie", "tmdbID": 1, "seerr": link()])
        await #expect(throws: SeerrError.notFound) {
            try await DiscoverCalls.handle("discover.title", payload, using: services(Fixtures(), SeerrClients()))
        }
        let failure = try #require(JSONSerialization.jsonObject(with: Reply.failure(SeerrError.badKey)) as? [String: Any])
        #expect((failure["error"] as? [String: Any])?["kind"] as? String == "seerr")
        #expect((failure["error"] as? [String: Any])?["failure"] as? String == "badKey")
    }

    @Test func findAnswersTheLibrarysItemOrWhenToAskAgain() async throws {
        let server = PlexServer(
            name: "Home", clientIdentifier: "machine-1", accessToken: "server-token",
            connections: [PlexConnection(uri: URL(string: "http://10.0.0.2:32400")!, isLocal: true)]
        )
        let identity = PlexClientIdentity(
            clientIdentifier: "test", product: "Marquee", version: "1", platform: "Android",
            platformVersion: "1", device: "test", deviceName: "test"
        )
        let library = PlexLibrary(server: server, identity: identity, transport: Item())
        let finder = SeerrPlexFinder()
        func find(_ params: [String: Any]) async throws -> [String: Any] {
            let payload = try JSONSerialization.data(withJSONObject: params)
            let data = try await SeerrCalls.find(payload, in: library, finder: finder)
            let reply = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
            return try #require(reply["ok"] as? [String: Any])
        }
        let found = try await find(["kind": "movie", "tmdbID": 603, "ratingKey": "9", "confirmed": true])
        #expect(found["ratingKey"] as? String == "9")
        let missing = try await find(["kind": "movie", "tmdbID": 604])
        #expect(missing["ratingKey"] == nil && missing["retryAfterMs"] as? Int == 20_000)
    }

    /// A server holding one film, `9`, and no libraries to look through.
    private struct Item: PlexTransport {
        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            let body = switch request.url.path {
            case "/identity": #"{"MediaContainer":{"machineIdentifier":"machine-1"}}"#
            case "/library/metadata/9": #"{"MediaContainer":{"Metadata":[{"ratingKey":"9","type":"movie","title":"Film"}]}}"#
            default: #"{"MediaContainer":{}}"#
            }
            return PlexHTTPResponse(status: 200, body: Data(body.utf8))
        }
    }
}
