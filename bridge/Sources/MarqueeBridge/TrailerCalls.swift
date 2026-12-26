import Foundation
import MarqueeCore

/// The calls behind a title page's trailer and the YouTube trailers settings page. The order, the waits and what is
/// remembered are Core's `TrailerFinder`; this file only carries them.
///
/// - `trailers.prepare {title, token?}` asks Plex ahead of the page's own details.
/// - `trailers.next {title, token?, library, videos?, item?, seerr?}` answers `{value, session?}` as Seerr's calls do:
///   `value` is `{source, video?, audio?}`, empty when nothing is left. `videos` are the ones TMDB lists for the title;
///   with `item`, a `ServerCall` and a `ratingKey`, they are asked of `seerr` when YouTube's turn comes.
/// - `trailers.drop {title, source}` leaves a source without a picture out for this title for a while.
///
/// `token` is the account's. The addresses that come back are signed and never logged.
enum TrailerCalls {
    static func handles(_ name: String) -> Bool { name.hasPrefix("trailers.") }

    static func handle(
        _ name: String, _ payload: Data, account: (String) throws -> PlexHTTPClient,
        library: (ServerCall) throws -> PlexLibrary, desk: TrailerDesk = .shared
    ) async throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        switch name {
        case "trailers.words":
            return try Reply.ok(WordsWire())
        case "trailers.address":
            switch try read(ServerSettings.self).parsed {
            case .success(let config): return try Reply.ok(Parsed(address: config.address.absoluteString))
            case .failure(let problem): return try Reply.ok(Parsed(problem: String(describing: problem), message: problem.message))
            }
        case "trailers.apply":
            let call = try read(ServerSettings.self)
            await desk.apply(YatteeSettings(isOn: call.isOn ?? false, config: try? call.parsed.get()))
            return try Reply.ok(Empty())
        case "trailers.check":
            return try Reply.ok(Checked(problem: await desk.check()?.message))
        case "trailers.prepare":
            let call = try read(TitleCall.self)
            try await desk.sign(in: call.token, as: call.token.map(account))
            await desk.finder.prepare(call.title.core)
            return try Reply.ok(Empty())
        case "trailers.next":
            let call = try read(TitleCall.self)
            try await desk.sign(in: call.token, as: call.token.map(account))
            let slot = call.seerr.flatMap { try? desk.clients.slot(for: $0, transport: desk.transport) }
            let server = try call.item.map { (key: $0.ratingKey, library: try library($0.server)) }
            let title = call.title.core
            let videos = (call.videos ?? []).map(\.core)
            let pick = await desk.finder.next(for: title, library: call.library ?? false) {
                guard let server, let client = slot?.client else { return videos }
                return await TrailerVideo.listed(for: server.key, kind: title.kind, in: server.library, seerr: client)
            }
            let wire = PickWire(pick)
            return try slot?.reply(wire) ?? Reply.ok(Answer(value: wire))
        case "trailers.drop":
            let call = try read(DropCall.self)
            await desk.finder.drop(call.source, for: call.title.core)
            return try Reply.ok(Empty())
        default:
            throw BridgeError.unknownMethod(name)
        }
    }

    private struct ServerSettings: Decodable {
        let isOn: Bool?
        let address: String
        let username: String
        let password: String

        var parsed: Result<YatteeConfig, YatteeConfig.Problem> {
            YatteeConfig.parse(address: address, username: username, password: password)
        }
    }

    private struct TitleCall: Decodable {
        let title: TitleWire
        let token: String?
        let library: Bool?
        let videos: [TrailerVideoWire]?
        let item: Item?
        let seerr: SeerrLink?

        struct Item: Decodable {
            let server: ServerCall
            let ratingKey: String
        }
    }

    private struct DropCall: Decodable {
        let title: TitleWire
        let source: TrailerSource
    }

    private struct TitleWire: Decodable {
        let kind: SeerrMediaKind
        let name: String
        let year: Int?
        /// A title on the server or the Watchlist has a guid, one of Discover's a TMDB id.
        let guid: String?
        let tmdbID: Int?

        var core: TrailerTitle {
            if let tmdbID { return TrailerTitle(kind: kind, name: name, year: year, externalID: "tmdb://\(tmdbID)") }
            return TrailerTitle(type: kind == .movie ? .movie : .show, guid: guid, name: name, year: year)
                ?? TrailerTitle(kind: kind, name: name, year: year)
        }
    }

    private struct Parsed: Encodable {
        var address: String?
        var problem: String?
        var message: String?
    }

    private struct Checked: Encodable {
        let problem: String?
    }

    private struct Answer: Encodable {
        let value: PickWire
    }

    private struct PickWire: Encodable {
        let source: TrailerSource?
        let video: String?
        let audio: String?

        init(_ pick: TrailerPick?) {
            source = pick?.source
            if case .online(let stream) = pick {
                video = stream.video.absoluteString
                audio = stream.audio?.absoluteString
            } else {
                video = nil
                audio = nil
            }
        }
    }

    private struct WordsWire: Encodable {
        let name = YatteeWording.name
        let row = YatteeWording.row
        let checking = YatteeWording.checking
        let connected = YatteeWording.connected
        let note = YatteeWording.note
    }
}

/// The app's one finder, and the account and Yattee server it asks.
actor TrailerDesk {
    static let shared = TrailerDesk(transport: OkHttpTransport.shared)

    nonisolated let finder: TrailerFinder
    nonisolated let transport: any PlexTransport
    nonisolated let clients: SeerrClients
    private var settings = YatteeSettings()
    private var token: String?

    init(transport: any PlexTransport, clients: SeerrClients = .shared) {
        self.transport = transport
        self.clients = clients
        finder = TrailerFinder(transport: transport)
    }

    func apply(_ settings: YatteeSettings) async {
        self.settings = settings
        await finder.setYouTube(settings.activeConfig)
    }

    /// Why the server cannot be used, or nil. Nothing is asked while YouTube trailers are off.
    func check() async -> YatteeError? {
        guard let config = settings.activeConfig else { return nil }
        do {
            try await YatteeClient(config: config, transport: transport).check()
            return nil
        } catch {
            return error as? YatteeError ?? .unreachable
        }
    }

    func sign(in token: String?, as http: PlexHTTPClient?) async {
        guard token != self.token else { return }
        self.token = token
        await finder.setPlex(http)
    }
}

/// A video TMDB lists for a title.
struct TrailerVideoWire: Codable {
    let youTubeID: String
    let name: String
    let isTeaser: Bool

    init(_ video: TrailerVideo) {
        youTubeID = video.youTubeID
        name = video.name
        isTeaser = video.isTeaser
    }

    var core: TrailerVideo { TrailerVideo(youTubeID: youTubeID, name: name, isTeaser: isTeaser) }
}
