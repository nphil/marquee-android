import Foundation
import MarqueeCore
import Synchronization
import Testing

@testable import MarqueeBridge

/// The Discover calls on a fake network where Plex, plex.tv, Seerr, Radarr, NZBGet and MDBList answer by host and path.
@Suite struct DiscoverCallsTests {
    private final class Network: PlexTransport, Sendable {
        let sent = Mutex<[PlexRequest]>([])
        /// Replies by host, or by `host/path`; anything else is a 404.
        private let answers: @Sendable (PlexRequest) -> Any?

        init(_ answers: @escaping @Sendable (PlexRequest) -> Any?) { self.answers = answers }

        var hosts: Set<String> { sent.withLock { Set($0.compactMap(\.url.host)) } }

        var writes: [String] { sent.withLock { $0.filter { $0.method != .get }.map { "\($0.method.rawValue) \($0.url.path)" } } }

        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            sent.withLock { $0.append(request) }
            guard let body = answers(request) else { return PlexHTTPResponse(status: 404, body: Data("{}".utf8)) }
            return PlexHTTPResponse(status: 200, body: try JSONSerialization.data(withJSONObject: body))
        }
    }

    private static func film(_ id: Int, _ name: String, media: [String: Any]? = nil) -> [String: Any] {
        var film: [String: Any] = [
            "id": id, "mediaType": "movie", "title": name, "releaseDate": "1990-05-0\(id % 9 + 1)", "posterPath": "/\(id).jpg", "voteCount": 900,
        ]
        film["mediaInfo"] = media
        return film
    }

    private static let identity = PlexClientIdentity(clientIdentifier: "test", version: "1", platformVersion: "1", device: "test", deviceName: "test")
    private static let server = PlexServer(
        name: "Home", clientIdentifier: "machine-1", accessToken: "server-token",
        connections: [PlexConnection(uri: URL(string: "http://plex.local:32400")!, isLocal: true)]
    )

    private func services(_ network: Network) -> DiscoverServices {
        DiscoverServices(
            library: { _ in PlexLibrary(server: Self.server, identity: Self.identity, transport: network) },
            account: { PlexHTTPClient(identity: Self.identity, token: $0, transport: network) },
            transport: network, clients: SeerrClients(), lists: MDBListClients(), histories: WatchHistories()
        )
    }

    private func call(_ method: String, _ params: [String: Any], on network: Network) async throws -> Any {
        let place: [String: Any] = ["seerr": ["address": "http://seerr.local:5055", "apiKey": String(repeating: "k", count: 40)]]
        let payload = try JSONSerialization.data(withJSONObject: place.merging(params) { $1 })
        let data = try await DiscoverCalls.handle(method, payload, using: services(network))
        let ok = try #require((JSONSerialization.jsonObject(with: data) as? [String: Any])?["ok"])
        return (ok as? [String: Any])?["value"] ?? ok
    }

    private var connection: [String: Any] { [
        "server": ["name": "Home", "clientIdentifier": "machine-1", "accessToken": "server-token", "isOwned": true, "isHome": true, "isPresent": true, "httpsRequired": false, "connections": []] as [String: Any],
    ] }

    @Test func aChoiceSurvivesTheTripToKotlinAndBack() throws {
        var filter = DiscoverFilter(kind: .movie, genres: [35], years: YearRange(from: 1990, to: 1999))
        filter.themes = [try #require(DiscoverTheme.Family.allCases.flatMap(\.themes).first), DiscoverTheme(keywordID: 1, name: "own", related: [2])]
        filter.excludedGenres = [27]
        filter.setMinimum(7, .imdb)
        filter.streaming = SeerrStreaming(provider: 8, region: "US", name: "Netflix")
        filter.length = .short
        filter.language = "da"
        filter.hideWatched = false
        filter.upcoming = true
        #expect(try JSONDecoder().decode(FilterWire.self, from: JSONEncoder().encode(FilterWire(filter))).core == filter)
    }

    @Test func aPageMarksWhatPlexTVSaysWasWatched() async throws {
        let network = Network { request in
            switch request.url.host {
            case "community.plex.tv":
                ["data": ["user": ["watchHistory": ["nodes": [["metadataItem": ["title": "Seen", "type": "MOVIE", "year": 1990]]]]]]]
            case "seerr.local": ["page": 1, "totalPages": 4, "results": [Self.film(1, "Seen"), Self.film(2, "New")]]
            default: nil
            }
        }
        let page = try #require(try await call("discover.page", [
            "filter": ["kind": "movie", "genres": [35], "years": ["from": 1990, "to": 1999]], "sort": "popular", "page": 1,
            "history": ["profile": "me", "token": "account-token"],
        ], on: network) as? [String: Any])
        let titles = try #require(page["titles"] as? [[String: Any]])
        #expect(titles.map { $0["name"] as? String } == ["Seen", "New"])
        #expect(titles.map { $0["watched"] as? Bool } == [true, false])
        #expect(page["totalPages"] as? Int == 4)
        #expect(network.hosts == ["community.plex.tv", "seerr.local"])
    }

    @Test func aScanSplitsOwnedFromTheRest() async throws {
        let network = Network { request in
            switch request.url.host {
            case "seerr.local":
                ["page": 1, "totalPages": 1, "results": [
                    Self.film(1, "Owned", media: ["status": 5, "ratingKey": "11", "plexUrl": "https://app.plex.tv/desktop#!/server/machine-1/details?key=1"]),
                    Self.film(2, "New"),
                ]]
            case "plex.local" where request.url.path == "/identity": ["MediaContainer": ["machineIdentifier": "machine-1"]]
            case "plex.local":
                ["MediaContainer": ["Metadata": [["ratingKey": "11", "type": "movie", "title": "Owned", "librarySectionID": 1, "Guid": [["id": "tmdb://1"]]] as [String: Any]]]]
            default: nil
            }
        }
        let found = try #require(try await call("discover.scan", connection.merging([
            "filter": ["kind": "movie", "themes": [["id": 10051, "name": "Heist"]]], "sort": "popular", "first": 1, "last": 1,
        ]) { $1 }, on: network) as? [String: Any])
        let library = try #require(found["library"] as? [[String: Any]])
        #expect(library.map { $0["tmdbID"] as? Int } == [1])
        #expect((library.first?["item"] as? [String: Any])?["ratingKey"] as? String == "11")
        #expect((found["more"] as? [[String: Any]])?.map { $0["tmdbID"] as? Int } == [2])
    }

    @Test func statusAsksOnlyTheServicesItIsGiven() async throws {
        let network = Network { request in
            switch (request.url.host, request.url.path) {
            case ("seerr.local", _): Self.film(1, "Film", media: ["status": 3, "requests": [["id": 1, "status": 2]]])
            case ("radarr.local", "/api/v3/movie"): [["id": 7, "hasFile": false, "isAvailable": true]]
            case ("radarr.local", "/api/v3/queue/details"):
                [["movieId": 7, "size": 100, "sizeleft": 38, "timeleft": "00:18:00", "status": "downloading", "downloadId": "n1"] as [String: Any]]
            default: nil
            }
        }
        let subjects: [String: Any] = ["subjects": [["kind": "movie", "tmdbID": 1]]]
        let plain = try #require(try await call("discover.status", subjects, on: network) as? [[String: Any]])
        #expect(plain.map { $0["state"] as? String } == ["requested"])
        #expect(network.hosts == ["seerr.local"])

        let radarr: [String: Any] = ["address": "http://radarr.local:7878", "key": String(repeating: "a", count: 32)]
        let live = try #require(try await call("discover.status", subjects.merging(["radarr": radarr]) { $1 }, on: network) as? [[String: Any]])
        let download = try #require(live.first?["download"] as? [String: Any])
        #expect(live.first?["state"] as? String == "downloading")
        #expect(download["percent"] as? Int == 62 && download["secondsLeft"] as? Double == 1080)
        #expect(download["bytesPerSecond"] == nil)
        #expect(network.hosts == ["seerr.local", "radarr.local"])
    }

    @Test func aDownloadThatStoppedIsReplacedByAnotherCopy() async throws {
        let network = Network { request in
            switch (request.url.host, request.url.path) {
            case ("seerr.local", _): Self.film(1, "Film", media: ["status": 3, "requests": [["id": 1, "status": 2]]])
            case ("radarr.local", "/api/v3/movie"): [["id": 7, "hasFile": false, "isAvailable": true]]
            case ("radarr.local", "/api/v3/queue/details"):
                [["id": 5, "movieId": 7, "size": 100, "sizeleft": 0, "status": "completed", "trackedDownloadStatus": "warning",
                  "trackedDownloadState": "importBlocked", "quality": ["quality": ["name": "WEBDL-1080p"]]] as [String: Any]]
            case ("radarr.local", "/api/v3/queue/5"): [:] as [String: Any]
            default: nil
            }
        }
        let params: [String: Any] = [
            "subjects": [["kind": "movie", "tmdbID": 1]],
            "radarr": ["address": "http://radarr.local:7878", "key": String(repeating: "a", count: 32)],
        ]
        let report = try #require((try await call("discover.status", params, on: network) as? [[String: Any]])?.first)
        #expect(report["state"] as? String == "needsAttention")
        #expect((report["problem"] as? [String: Any])?["isImport"] as? Bool == true)
        #expect((report["steps"] as? [[String: Any]])?.last?["state"] as? String == "failed")
        _ = try await call("discover.anotherCopy", params, on: network)
        #expect(network.writes == ["DELETE /api/v3/queue/5"])
    }

    @Test func connectionTestsSayWhatIsWrong() async throws {
        let network = Network { _ in nil }
        let nzbget = try #require(try await call("nzbget.status", ["address": "http://nzbget.local:6789"], on: network) as? [String: Any])
        #expect(nzbget["problem"] as? String == "notNZBGet")
        let address = try #require(try await call("nzbget.address", ["address": "nzbget"], on: network) as? [String: Any])
        #expect(address["problem"] as? String == "scheme")
        let list = try #require(try await call("mdblist.account", ["key": "short key", "userAgent": "Marquee"], on: network) as? [String: Any])
        #expect(list["problem"] as? String == "badKey" && list["message"] as? String != nil)
    }
}
