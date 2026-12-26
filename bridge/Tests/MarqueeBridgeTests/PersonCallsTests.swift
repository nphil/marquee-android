import Foundation
import MarqueeCore
import Synchronization
import Testing

@testable import MarqueeBridge

/// The performer page through the bridge, on a fake network where Plex, Seerr and the photo service answer by address.
@Suite struct PersonCallsTests {
    private static let photoToken = "mray-secret-token"
    private static let plexToken = "plex-secret-token"
    private static let seerrKey = String(repeating: "k", count: 40)

    private final class Network: PlexTransport, Sendable {
        private let log = Mutex<[PlexRequest]>([])
        /// Whether the photo service is still finding photos.
        let building = Mutex(false)

        func requests(to path: String) -> [PlexRequest] { log.withLock { $0.filter { $0.url.path == path } } }

        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            log.withLock { $0.append(request) }
            let body: [String: Any]
            switch request.url.path {
            case "/identity": body = ["MediaContainer": ["machineIdentifier": "machine-1"]]
            case "/library/metadata/10":
                body = ["MediaContainer": ["Metadata": [["ratingKey": "10", "type": "movie", "title": "Pilot", "Guid": [["id": "tmdb://900"]]]]]]
            case "/library/people/7/media":
                body = ["MediaContainer": ["Metadata": [["ratingKey": "11", "type": "movie", "title": "Held", "year": 2001]]]]
            case "/api/v1/movie/900": body = ["id": 900, "credits": ["cast": [["id": 500, "name": "Dana Rivers", "character": "Sam"]]]]
            case "/api/v1/person/500":
                body = ["id": 500, "name": "Dana Rivers", "knownForDepartment": "Acting", "profilePath": "/face.jpg", "biography": "An actor."]
            case "/api/v1/person/500/combined_credits":
                body = ["cast": [["id": 5, "mediaType": "movie", "title": "Elsewhere", "posterPath": "/e.jpg", "voteCount": 9, "character": "Jo"]]]
            case "/v1/photos":
                let more = building.withLock { $0 }
                body = ["status": more ? "building" : "ready", "photos": (more ? ["a"] : ["a", "b"]).map {
                    ["id": $0, "source": "tmdb", "url": "https://image.tmdb.org/t/p/w780/\($0).jpg", "thumb": "https://image.tmdb.org/t/p/w185/\($0).jpg"]
                }]
            default: return PlexHTTPResponse(status: 404, body: Data("{}".utf8))
            }
            return PlexHTTPResponse(status: 200, body: try JSONSerialization.data(withJSONObject: body))
        }
    }

    /// Core's waits a thousand times faster: the ten seconds between two photo requests are ten milliseconds.
    private static func quick() -> MRayClock {
        let start = ContinuousClock.now
        return MRayClock(
            now: { Int((ContinuousClock.now - start) / .milliseconds(1)) * 1000 },
            sleep: { try await Task.sleep(until: start.advanced(by: .milliseconds($0 / 1000 + 1)), clock: .continuous) }
        )
    }

    private final class Screen {
        let network = Network()
        let hub: MRayHub
        let pages = PersonPages()
        let clients = SeerrClients()
        let clock = PersonCallsTests.quick()
        let library: PlexLibrary
        let server = PlexServer(
            name: "Home", clientIdentifier: "machine-1", accessToken: PersonCallsTests.plexToken,
            connections: [PlexConnection(uri: URL(string: "http://192.0.2.10:32400")!, isLocal: true)]
        )
        private(set) var replies = ""

        init(mray: Bool) async throws {
            hub = MRayHub(transport: network)
            let config = try MRayConfig.parse(address: "http://mray.local:8080", token: PersonCallsTests.photoToken).get()
            await hub.apply(MRaySettings(isOn: mray, config: config))
            library = PlexLibrary(
                server: server,
                identity: PlexClientIdentity(clientIdentifier: "client-1", version: "1.0", platformVersion: "14", device: "Pad", deviceName: "Pad"),
                transport: network
            )
        }

        @discardableResult
        func call(_ name: String, _ fields: [String: Any]) async throws -> [String: Any] {
            let reply = try await PersonCalls.handle(
                name, JSONSerialization.data(withJSONObject: fields), library: { _ in library }, pages: pages,
                clients: clients, hub: hub, transport: network, clock: clock
            )
            replies += String(decoding: reply, as: UTF8.self)
            return try #require((try JSONSerialization.jsonObject(with: reply) as? [String: Any])?["ok"] as? [String: Any])
        }

        func open() async throws -> String {
            let page = try await call("person.open", [
                "server": JSONSerialization.jsonObject(with: JSONEncoder().encode(server)),
                "subject": ["name": "Dana Rivers", "plexPersonID": "7", "character": "Sam",
                            "title": ["ratingKey": "10", "type": "movie", "title": ""]],
                "seerr": ["address": "http://seerr.local:5055", "apiKey": PersonCallsTests.seerrKey],
            ])
            return try #require(page["id"] as? String)
        }

        /// The first state from `seen` on that `fits`.
        func state(_ id: String, after seen: Int = 0, _ fits: ([String: Any]) -> Bool) async throws -> [String: Any] {
            var seen = seen
            while true {
                let state = try await call("person.next", ["id": id, "seen": seen])
                if fits(state) { return state }
                seen = try #require(state["revision"] as? Int)
            }
        }
    }

    private static func photos(_ state: [String: Any]) -> [String] {
        (state["photos"] as? [[String: Any]])?.compactMap { $0["id"] as? String } ?? []
    }

    @Test(.timeLimit(.minutes(1))) func aCastEntryBecomesAPageAndNoTokenComesBack() async throws {
        let screen = try await Screen(mray: true)
        let id = try await screen.open()
        let state = try await screen.state(id) { $0["isLoading"] as? Bool == false && Self.photos($0).count == 3 }
        #expect(state["tmdbID"] as? Int == 500 && state["biography"] as? [String] == ["An actor."])
        #expect((state["library"] as? [[String: Any]])?.map { $0["ratingKey"] as? String } == ["11"])
        #expect((state["others"] as? [[String: Any]])?.map { $0["name"] as? String } == ["Elsewhere"])
        #expect(Self.photos(state) == ["portrait", "a", "b"])
        #expect(screen.network.requests(to: "/v1/photos").first?.restrictToOrigin == true)
        for secret in [Self.photoToken, Self.plexToken, Self.seerrKey] { #expect(!screen.replies.contains(secret)) }
        await screen.pages.close(id)
    }

    @Test(.timeLimit(.minutes(1))) func withMRayOffNoPhotoIsAskedFor() async throws {
        let screen = try await Screen(mray: false)
        let id = try await screen.open()
        let state = try await screen.state(id) { $0["isLoading"] as? Bool == false }
        #expect(Self.photos(state) == ["portrait"])
        try await Task.sleep(for: .milliseconds(40))
        #expect(screen.network.requests(to: "/v1/photos").isEmpty)
        await screen.pages.close(id)
    }

    @Test(.timeLimit(.minutes(1))) func anOpenGalleryKeepsItsListAndClosingThePageStopsTheAsking() async throws {
        let screen = try await Screen(mray: true)
        screen.network.building.withLock { $0 = true }
        let id = try await screen.open()
        let first = try await screen.state(id) { Self.photos($0) == ["portrait", "a"] && $0["isLoading"] as? Bool == false }
        try await screen.call("person.gallery", ["id": id, "open": true])
        screen.network.building.withLock { $0 = false }
        let complete = try await screen.state(id, after: first["revision"] as! Int) { $0["isBuilding"] as? Bool == false }
        #expect(Self.photos(complete) == ["portrait", "a"])
        try await screen.call("person.gallery", ["id": id, "open": false])
        _ = try await screen.state(id, after: complete["revision"] as! Int) { Self.photos($0).count == 3 }

        screen.network.building.withLock { $0 = true }
        let other = try await screen.open()
        _ = try await screen.state(other) { $0["isBuilding"] as? Bool == true }
        let page = try await screen.pages.page(other)
        try await screen.call("person.close", ["id": other])
        await #expect(throws: CancellationError.self) { try await page.next(after: 0) }
        try await Task.sleep(for: .milliseconds(20))
        let asked = screen.network.requests(to: "/v1/photos").count
        try await Task.sleep(for: .milliseconds(60))
        #expect(screen.network.requests(to: "/v1/photos").count == asked)
        await screen.pages.close(id)
    }
}
