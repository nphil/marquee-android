import Foundation
import MarqueeCore
import Synchronization
import Testing

@testable import MarqueeBridge

/// M-Ray through the bridge on a scripted server: what leaves the device, and what comes back to Kotlin.
@Suite struct MRayCallsTests {
    private static let token = "mray-secret-token"
    private static let address = "http://mray.local:8080"

    private final class Server: PlexTransport, Sendable {
        private let log = Mutex<[PlexRequest]>([])
        private let up: Bool

        init(up: Bool = true) { self.up = up }

        var requests: [PlexRequest] { log.withLock { $0 } }

        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            log.withLock { $0.append(request) }
            guard up else { throw NetworkFailure.offline }
            func person(_ id: Int, _ name: String) -> [String: Any] {
                ["tmdb_person_id": id, "name": name, "character": "Role \(id)", "headshot_url": "https://img.example/\(id).jpg"]
            }
            let body: [String: Any] = switch request.url.path {
            case "/v1/trivia":
                ["status": "ready", "trivia": [
                    ["id": 11, "text": "First.", "source": "fandom", "fresh": true],
                    ["id": 12, "text": "Second.", "source": "reddit", "fresh": true],
                    ["id": 13, "text": "Old.", "source": "reddit", "fresh": false],
                ]]
            case "/v1/scene":
                [
                    "status": "ready", "frame": ["position_ms": 1000, "width": 1920, "height": 800],
                    "faces": [person(1, "Ada Vale").merging(
                        ["confidence": 0.95, "box": ["x": 0.4, "y": 0.2, "w": 0.1, "h": 0.2]]
                    ) { $1 }],
                    "cast": [person(2, "Bo Reed")], "trivia": [["text": "A fact.", "source": "fandom"]],
                ]
            default:
                ["ok": true, "version": "1.0", "enabled": true, "amazon": ["configured": true, "enabled": true, "used": 40, "limit": 900, "stopped": false]]
            }
            return PlexHTTPResponse(status: 200, body: try JSONSerialization.data(withJSONObject: body))
        }
    }

    /// Core's waits at twenty times the speed.
    private static func quick() -> MRayClock {
        let start = ContinuousClock.now
        return MRayClock(
            now: { Int((ContinuousClock.now - start) / .milliseconds(1)) * 20 },
            sleep: { try await Task.sleep(until: start.advanced(by: .milliseconds($0 / 20 + 1)), clock: .continuous) }
        )
    }

    private final class Screen {
        let hub: MRayHub
        let services = PlayServices(
            library: { _ in throw PlexError.noConnections }, sessions: PlaySessions(), links: LinkStore(), anime: AnimeLookup()
        )
        let session: PlaySession

        init(_ server: Server) async throws {
            hub = MRayHub(transport: server, clock: MRayCallsTests.quick())
            session = services.sessions.open(nil, library: nil)
            let item: [String: Any] = [
                "ratingKey": "301", "key": "/library/metadata/301", "type": "movie", "title": "Film",
                "Role": [["id": 77, "tag": "Ada Vale", "role": "Kes", "thumb": "/ada.jpg"], ["id": 78, "tag": "Cy Moor", "thumb": "/cy.jpg"]],
            ]
            let film = try JSONDecoder().decode(PlexMetadata.self, from: JSONSerialization.data(withJSONObject: item))
            await session.begin(film, subtitles: nil, adaptive: nil, address: nil, conversion: nil)
        }

        /// The reply's object; `text` is what crossed the bridge.
        @discardableResult
        func call(_ name: String, _ fields: [String: Any] = [:]) async throws -> (ok: [String: Any], text: String) {
            let reply = try await MRayCalls.handle(name, JSONSerialization.data(withJSONObject: fields), using: services, hub: hub)
            let ok = (try JSONSerialization.jsonObject(with: reply) as? [String: Any])?["ok"] as? [String: Any]
            return (try #require(ok), String(decoding: reply, as: UTF8.self))
        }

        func apply(on: Bool, readFile: URL? = nil) async throws {
            var fields: [String: Any] = ["isOn": on, "address": MRayCallsTests.address, "token": MRayCallsTests.token]
            fields["readFile"] = readFile?.path
            try await call("mray.apply", fields)
        }

        func pause() async throws {
            try await call("mray.player", ["event": "paused", "session": session.id, "positionMs": 1000])
        }

        /// The numbers of the facts in the pause's state, once the list is in.
        func facts() async throws -> [Int] {
            var seen = 0
            while true {
                let state = try await call("mray.next", ["seen": seen]).ok
                if state["phase"] as? String == "ready", let trivia = state["trivia"] as? [[String: Any]], !trivia.isEmpty {
                    return trivia.compactMap { $0["id"] as? Int }
                }
                seen = try #require(state["revision"] as? Int)
            }
        }

        /// States from the first on, until one is in `phase`.
        func state(_ phase: String) async throws -> [String: Any] {
            var seen = 0
            while true {
                let state = try await call("mray.next", ["seen": seen]).ok
                if state["phase"] as? String == phase { return state }
                seen = try #require(state["revision"] as? Int)
            }
        }
    }

    @Test func offSendsNothingWhateverThePlayerReports() async throws {
        let server = Server()
        let screen = try await Screen(server)
        try await screen.apply(on: false)
        try await screen.call("mray.player", ["event": "playing", "session": screen.session.id])
        try await screen.pause()
        #expect(try await screen.call("mray.status").ok.isEmpty)
        try await Task.sleep(for: .milliseconds(80))
        #expect(server.requests.isEmpty)
    }

    @Test func aPauseShowsTheFacesWithTheirPlexPeopleAndThePlacementNamesTheRow() async throws {
        let server = Server()
        let screen = try await Screen(server)
        try await screen.apply(on: true)
        try await screen.pause()
        let state = try await screen.state("ready")
        let face = try #require((state["faces"] as? [[String: Any]])?.first)
        let person = try #require(face["person"] as? [String: Any])
        #expect(person["firstName"] as? String == "Ada" && person["personID"] as? String == "77")
        #expect((state["trivia"] as? [[String: Any]])?.first?["source"] as? String == "Fandom")

        // No room for a tag anywhere: Ada joins the row.
        let size: [String: Any] = ["width": 5000, "height": 50]
        let request: [String: Any] = [
            "faces": [["id": person["id"]!, "box": face["box"]!, "fullSize": size, "firstNameSize": size]],
            "picture": ["x": 0, "y": 0, "width": 1000, "height": 500], "screen": ["width": 1000, "height": 500],
            "safeArea": ["top": 0, "left": 0, "bottom": 0, "right": 0],
            "play": ["x": 460, "y": 210, "width": 80, "height": 80], "keepOut": [], "style": "tags",
        ]
        let revision = try #require(state["revision"] as? Int)
        let placed = try #require(try await screen.call("mray.place", ["revision": revision, "request": request]).ok["placement"] as? [String: Any])
        #expect((placed["tags"] as? [Any])?.isEmpty == true)
        #expect((placed["castRow"] as? [[String: Any]])?.map { $0["name"] as? String } == ["Ada Vale", "Bo Reed"])
        #expect(try await screen.call("mray.place", ["revision": revision + 1, "request": request]).ok["placement"] == nil)

        try await screen.call("mray.player", ["event": "playing", "session": screen.session.id])
        let hidden = try await screen.call("mray.next", ["seen": revision]).ok
        #expect(hidden["phase"] as? String == "hidden")
        #expect(server.requests.allSatisfy { $0.restrictToOrigin && $0.headers["Authorization"] == "Bearer \(Self.token)" })
    }

    @Test(.timeLimit(.minutes(1))) func aReadFactIsGoneAtTheNextPauseAndTheServerIsTold() async throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appendingPathComponent("mray-read.json")
        let server = Server()
        let screen = try await Screen(server)
        try await screen.apply(on: true, readFile: file)
        try await screen.pause()
        #expect(try await screen.facts() == [11, 12])

        try await screen.call("mray.read", ["id": 11])
        var told: PlexRequest?
        while told == nil {
            try await Task.sleep(for: .milliseconds(10))
            told = server.requests.first { $0.url.path == "/v1/trivia/shown" }
        }
        #expect(told?.method == .post)
        let body = try JSONSerialization.jsonObject(with: try #require(told?.body)) as? [String: [Int]]
        #expect(body == ["ids": [11]])
        #expect(FileManager.default.fileExists(atPath: file.path))

        try await screen.call("mray.player", ["event": "playing", "session": screen.session.id])
        _ = try await screen.state("hidden")
        try await screen.pause()
        #expect(try await screen.facts() == [12])
    }

    @Test func offReadsNothingSendsNothingAndWritesNothing() async throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let server = Server()
        let screen = try await Screen(server)
        try await screen.apply(on: false, readFile: folder.appendingPathComponent("mray-read.json"))
        try await screen.call("mray.read", ["id": 11])
        try await Task.sleep(for: .milliseconds(80))
        #expect(server.requests.isEmpty)
        #expect(!FileManager.default.fileExists(atPath: folder.path))
    }

    @Test func aServerThatDoesNotAnswerGivesTheTitlesOwnCast() async throws {
        let screen = try await Screen(Server(up: false))
        try await screen.apply(on: true)
        try await screen.pause()
        let cast = try #require(try await screen.state("ownCast")["cast"] as? [[String: Any]])
        #expect(cast.map { $0["personID"] as? String } == ["77", "78"])
    }

    @Test func theSettingsPageGetsCoresWordsAndNeverTheToken() async throws {
        let screen = try await Screen(Server())
        let fields = ["address": Self.address, "token": Self.token]
        let on = try await screen.call("mray.turnOn", fields)
        #expect(on.ok["amazon"] as? String == "On")
        #expect(on.ok["amazonUsage"] as? String == "Used this month 40 of 900 frames")
        let parsed = try await screen.call("mray.address", fields)
        #expect(parsed.ok["address"] as? String == Self.address)
        #expect(!on.text.contains(Self.token) && !parsed.text.contains(Self.token))
        #expect(try await screen.call("mray.address", ["address": "http://mray.example.com", "token": "t"]).ok["problem"] as? String == "plaintext")

        let down = try await Screen(Server(up: false))
        #expect(try await down.call("mray.turnOn", fields).ok["problem"] as? String == MRayError.unreachable.message)
    }

    @Test(.timeLimit(.minutes(1))) func aCancelledWaitForTheNextStateEnds() async throws {
        let screen = try await Screen(Server())
        let services = screen.services, hub = screen.hub
        let waiting = Task { try await MRayCalls.handle("mray.next", Data(#"{"seen":0}"#.utf8), using: services, hub: hub) }
        try await Task.sleep(for: .milliseconds(20))
        waiting.cancel()
        await #expect(throws: CancellationError.self) { try await waiting.value }
    }
}
