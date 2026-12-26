import Foundation
import MarqueeCore
import Synchronization
import Testing

@testable import MarqueeBridge

/// Trailers through the bridge on scripted hosts: what leaves the device, and what comes back to Kotlin.
@Suite struct TrailerCallsTests {
    private static let password = "yattee-secret-word"
    private static let token = "account-token"
    private static var film: [String: Any] { ["kind": "movie", "name": "Night Harbor", "year": 2024, "tmdbID": 603] }

    /// Plex's catalogue with one trailer, its video host, a Yattee server and a Seerr that lists one video.
    private final class Hosts: PlexTransport, Sendable {
        private let log = Mutex<[PlexRequest]>([])

        var requests: [PlexRequest] { log.withLock { $0 } }

        func sent(to host: String) -> Int { requests.count { $0.url.host == host } }

        func send(_ request: PlexRequest) async throws -> PlexHTTPResponse {
            log.withLock { $0.append(request) }
            func json(_ body: Any, status: Int = 200) throws -> PlexHTTPResponse {
                PlexHTTPResponse(status: status, body: try JSONSerialization.data(withJSONObject: body))
            }
            switch (request.url.host, request.url.path) {
            case ("discover.provider.plex.tv", "/library/metadata/matches"):
                return try json(["MediaContainer": ["Metadata": [["ratingKey": "cat1", "type": "movie", "title": "Night Harbor"]]]])
            case ("discover.provider.plex.tv", "/library/metadata/cat1/extras"):
                return try json(["MediaContainer": ["Metadata": [[
                    "ratingKey": "t1", "type": "clip", "subtype": "trailer", "extraType": 1, "title": "Trailer",
                    "Media": [["videoResolution": "1080", "Part": [["key": "https://video.example/t1.mp4"]]]],
                ]]]])
            case ("tube.example", "/api/v1/videos/listed00"):
                return try json(["adaptiveFormats": [
                    ["type": "video/mp4; codecs=\"avc1.64\"", "width": 1920, "height": 1080, "bitrate": "9", "url": "https://tube.example/relay?v"],
                    ["type": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": "128", "url": "https://tube.example/relay?a"],
                ]])
            case ("tube.example", "/api/v1/search/suggestions"):
                return try json([:] as [String: Any], status: 401)
            default:
                throw NetworkFailure.cannotConnect
            }
        }
    }

    private let hosts = Hosts()
    private let desk: TrailerDesk

    init() {
        desk = TrailerDesk(transport: hosts, clients: SeerrClients())
    }

    /// The reply's object; `text` is what crossed the bridge.
    @discardableResult
    private func call(_ name: String, _ fields: [String: Any]) async throws -> (ok: [String: Any], text: String) {
        let hosts = hosts
        let identity = PlexClientIdentity(clientIdentifier: "client-1", version: "1.0", platformVersion: "14", device: "Pad", deviceName: "Pad")
        let reply = try await TrailerCalls.handle(
            name, JSONSerialization.data(withJSONObject: fields),
            account: { PlexHTTPClient(identity: identity, token: $0, transport: hosts, retryDelay: .zero) },
            library: { _ in throw PlexError.noConnections }, desk: desk
        )
        let ok = (try JSONSerialization.jsonObject(with: reply) as? [String: Any])?["ok"] as? [String: Any]
        return (try #require(ok), String(decoding: reply, as: UTF8.self))
    }

    private func next(library: Bool = false) async throws -> [String: Any] {
        let videos: [[String: Any]] = [["youTubeID": "listed00", "name": "Official Trailer", "isTeaser": false]]
        let reply = try await call("trailers.next", ["title": Self.film, "token": Self.token, "library": library, "videos": videos])
        #expect(!reply.text.contains(Self.token) && !reply.text.contains(Self.password))
        return try #require(reply.ok["value"] as? [String: Any])
    }

    private func apply(on: Bool) async throws {
        try await call("trailers.apply", ["isOn": on, "address": "https://tube.example", "username": "viewer", "password": Self.password])
    }

    @Test func theSourcesComeInOrderAndEndEmpty() async throws {
        try await apply(on: true)
        #expect(try await next(library: true)["source"] as? String == "library")
        try await call("trailers.drop", ["title": Self.film, "source": "library"])
        let plex = try await next(library: true)
        #expect(plex["source"] as? String == "plex")
        #expect(plex["video"] as? String == "https://video.example/t1.mp4" && plex["audio"] == nil)
        try await call("trailers.drop", ["title": Self.film, "source": "plex"])
        let youTube = try await next(library: true)
        #expect(youTube["source"] as? String == "youtube")
        #expect(youTube["audio"] as? String == "https://tube.example/relay?a")
        try await call("trailers.drop", ["title": Self.film, "source": "youtube"])
        #expect(try await next(library: true).isEmpty)
    }

    @Test func theAccountTokenGoesOnlyToPlexAndTheLoginOnlyToYattee() async throws {
        try await apply(on: true)
        _ = try await next()
        try await call("trailers.drop", ["title": Self.film, "source": "plex"])
        _ = try await next()
        for request in hosts.requests {
            let sent = "\(request.headers) \(request.url)"
            #expect(sent.contains(Self.token) == (request.url.host == "discover.provider.plex.tv"))
            #expect((request.headers["Authorization"] != nil) == (request.url.host == "tube.example"))
        }
    }

    @Test func nothingReachesYatteeWhileItIsOff() async throws {
        try await apply(on: false)
        try await call("trailers.drop", ["title": Self.film, "source": "plex"])
        #expect(try await next().isEmpty)
        #expect(try await call("trailers.check", [:]).ok.isEmpty)
        #expect(hosts.sent(to: "tube.example") == 0)
    }

    @Test func theCheckSaysWhyTheServerCannotBeUsed() async throws {
        try await apply(on: true)
        let reply = try await call("trailers.check", [:])
        #expect(reply.ok["problem"] as? String == YatteeError.refusedLogin.message)
        #expect(!reply.text.contains(Self.password))
    }

    @Test func aTypedAddressIsCheckedWithoutAskingIt() async throws {
        func parse(_ address: String, password: String) async throws -> [String: Any] {
            try await call("trailers.address", ["address": address, "username": "viewer", "password": password]).ok
        }
        #expect(try await parse("https://tube.example/", password: "x")["address"] as? String == "https://tube.example")
        #expect(try await parse("tube.example", password: "x")["problem"] as? String == "scheme")
        let short = try await parse("https://tube.example", password: "")
        #expect(short["problem"] as? String == "password" && (short["message"] as? String)?.isEmpty == false)
        #expect(hosts.requests.isEmpty)
    }
}
