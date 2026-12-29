import Foundation
import MarqueeCore

/// M-Ray's calls: the settings page's address check, switch and status, what the player reports, and the pause screen's
/// state and tag placement. Everything is decided in Core; this file only carries it. The token comes in with the
/// settings and is never part of a reply.
///
/// Core's engine pushes its states, and Kotlin only asks questions, so `mray.next` is held until there is a state newer
/// than the one the caller has. Cancelling the call lets go of it.
enum MRayCalls {
    static func handles(_ name: String) -> Bool { name.hasPrefix("mray.") }

    static func handle(
        _ name: String, _ payload: Data, using services: PlayServices, hub: MRayHub = .shared
    ) async throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        switch name {
        case "mray.words":
            return try Reply.ok(WordsWire())
        case "mray.address":
            let call = try read(ServerCall.self)
            switch MRayConfig.parse(address: call.address, token: call.token) {
            case .success(let config): return try Reply.ok(Parsed(address: config.address.absoluteString))
            case .failure(let problem): return try Reply.ok(Parsed(problem: String(describing: problem)))
            }
        case "mray.apply":
            let call = try read(SettingsCall.self)
            let config = try? MRayConfig.parse(address: call.address, token: call.token).get()
            if let path = call.readFile { await hub.remember(in: URL(fileURLWithPath: path)) }
            await hub.apply(MRaySettings(isOn: call.isOn, config: config))
            return try Reply.ok(Empty())
        case "mray.turnOn":
            let call = try read(ServerCall.self)
            let config = try MRayConfig.parse(address: call.address, token: call.token).get()
            return try await connection { try await hub.turnOn(config) }
        case "mray.status":
            return try await connection { try await hub.engine.status() }
        case "mray.player":
            let call = try read(PlayerCall.self)
            await hub.report(call, session: call.session.flatMap { try? services.session($0) })
            return try Reply.ok(Empty())
        case "mray.read":
            await hub.read(try read(ReadCall.self).id)
            return try Reply.ok(Empty())
        case "mray.next":
            return try Reply.ok(try await hub.next(after: read(NextCall.self).seen))
        case "mray.place":
            let call = try read(PlaceCall.self)
            return try Reply.ok(Placed(placement: await hub.place(call.request, for: call.revision)))
        default:
            throw BridgeError.unknownMethod(name)
        }
    }

    private static func connection(_ ask: () async throws -> MRayStatus?) async throws -> Data {
        do {
            return try Reply.ok(ConnectionWire(try await ask()))
        } catch let error as MRayError {
            return try Reply.ok(ConnectionWire(problem: error.message))
        }
    }

    private struct ServerCall: Decodable {
        let address: String
        let token: String
    }

    private struct SettingsCall: Decodable {
        let isOn: Bool
        let address: String
        let token: String
        /// Where Core keeps the numbers of the facts read on this device.
        let readFile: String?
    }

    private struct ReadCall: Decodable {
        let id: Int
    }

    struct PlayerCall: Decodable {
        enum Event: String, Decodable { case playing, paused, seeking, closed }

        let event: Event
        /// The play session, whose item is the title. None, or one that has ended, is a title M-Ray ignores.
        let session: String?
        let positionMs: Int?
    }

    private struct NextCall: Decodable {
        let seen: Int
    }

    private struct PlaceCall: Decodable {
        /// The state the faces came from.
        let revision: Int
        let request: MRayLayoutRequest
    }

    private struct Placed: Encodable {
        let placement: MRayPlacementWire?
    }

    private struct Parsed: Encodable {
        var address: String?
        var problem: String?
    }
}

/// The app's one engine and the states it has published.
actor MRayHub {
    static let shared = MRayHub(transport: OkHttpTransport.shared)

    let engine: MRayEngine
    /// What a person page reads before each request for photos.
    private(set) var settings = MRaySettings()
    private var state = MRayState.hidden
    private var revision = 0
    private var pump: Task<Void, Never>?
    private var waiting: [UUID: CheckedContinuation<Void, Never>] = [:]
    private var remembers = false
    /// Counts the player's reports, so a late answer about an earlier pause is dropped.
    private var reports = 0

    init(transport: any PlexTransport, clock: MRayClock = .steady()) {
        engine = MRayEngine(transport: OriginRestrictedTransport(upstream: transport), clock: clock)
    }

    /// Core takes the file once, before the first settings.
    func remember(in file: URL) async {
        guard !remembers else { return }
        remembers = true
        await engine.remember(in: file)
    }

    /// A fact was in view long enough to read.
    func read(_ fact: Int) async {
        await engine.read(fact)
    }

    func apply(_ settings: MRaySettings) async {
        self.settings = settings
        await engine.apply(settings)
    }

    func turnOn(_ config: MRayConfig) async throws -> MRayStatus {
        settings = MRaySettings(isOn: true, config: config)
        return try await engine.turnOn(config)
    }

    /// The first state newer than `seen`, waiting for it if need be.
    func next(after seen: Int) async throws -> MRayStateWire {
        listen()
        while revision == seen {
            let id = UUID()
            await withTaskCancellationHandler {
                await withCheckedContinuation { continuation in
                    if Task.isCancelled { continuation.resume() } else { waiting[id] = continuation }
                }
            } onCancel: {
                Task { await self.release(id) }
            }
            try Task.checkCancellation()
        }
        return MRayStateWire(state, revision: revision)
    }

    func report(_ call: MRayCalls.PlayerCall, session: PlaySession?) async {
        reports += 1
        guard settings.activeConfig != nil else { return }
        let item = await session?.item
        let title = item.flatMap(MRayTitle.init)
        switch call.event {
        case .playing: await engine.playing(title)
        case .seeking: await engine.seeking()
        case .closed: await engine.closed()
        case .paused:
            let position = call.positionMs ?? 0
            let own = item.map { MRayPerson.ownCast($0) } ?? []
            await engine.paused(title, positionMs: position, ownCast: own)
            guard own.isEmpty, title != nil, let item, item.type == .episode, let show = item.grandparentRatingKey,
                  let library = session?.library else { return }
            // Beside the report, so the next one is not held up by the server.
            let report = reports
            Task {
                guard let show = try? await library.metadata(show) else { return }
                await self.fillIn(MRayPerson.ownCast(item, show: show), title: title, positionMs: position, report: report)
            }
        }
    }

    private func fillIn(_ cast: [MRayPerson], title: MRayTitle?, positionMs: Int, report: Int) async {
        guard report == reports, !cast.isEmpty else { return }
        await engine.paused(title, positionMs: positionMs, ownCast: cast)
    }

    /// The tags of the state numbered `revision` and the cast row beside them, or nil when that state has passed.
    func place(_ request: MRayLayoutRequest, for revision: Int) -> MRayPlacementWire? {
        guard revision == self.revision else { return nil }
        let result = MRayTagLayout.place(request)
        return MRayPlacementWire(
            tags: result.tags, usesFirstNames: result.usesFirstNames,
            castRow: state.castRow(unplaced: result.fallback).map(MRayPersonWire.init)
        )
    }

    private func listen() {
        guard pump == nil else { return }
        pump = Task {
            for await next in engine.updates {
                state = next
                revision += 1
                let ready = waiting.values
                waiting = [:]
                ready.forEach { $0.resume() }
            }
        }
    }

    private func release(_ id: UUID) {
        waiting.removeValue(forKey: id)?.resume()
    }
}

struct MRayStateWire: Encodable {
    let revision: Int
    let phase: MRayState.Phase
    let faces: [Face]
    let cast: [MRayPersonWire]
    let trivia: [Trivia]
    let frame: MRaySize?
    let isVoiceCast: Bool

    struct Face: Encodable {
        let person: MRayPersonWire
        let box: MRayRect
    }

    struct Trivia: Encodable {
        let id: Int?
        let text: String
        let source: String?
        let url: String?
    }

    init(_ state: MRayState, revision: Int) {
        self.revision = revision
        phase = state.phase
        faces = state.faces.map { Face(person: MRayPersonWire($0.person), box: $0.box) }
        cast = state.castRow(unplaced: []).map(MRayPersonWire.init)
        trivia = state.trivia.map { Trivia(id: $0.id, text: $0.text, source: $0.sourceName, url: $0.url) }
        frame = state.frame
        isVoiceCast = state.isVoiceCast
    }
}

struct MRayPersonWire: Encodable {
    let id: String
    let name: String
    let firstName: String
    let character: String?
    let photo: String
    let tmdbID: Int?
    /// The Plex person whose titles the card lists; nil for someone this server does not know.
    let personID: String?

    init(_ person: MRayPerson) {
        id = person.id
        name = person.name
        firstName = person.firstName
        character = person.character
        photo = person.photo
        tmdbID = person.tmdbID
        personID = person.plexPersonID
    }
}

struct MRayPlacementWire: Encodable {
    let tags: [MRayLayoutResult.Tag]
    let usesFirstNames: Bool
    let castRow: [MRayPersonWire]
}

private struct ConnectionWire: Encodable {
    var enabled: Bool?
    var amazon: String?
    var amazonUsage: String?
    var problem: String?

    init(problem: String) { self.problem = problem }

    init(_ status: MRayStatus?) {
        enabled = status?.enabled
        amazon = status?.amazon?.label
        // A count means something only once Amazon is set up.
        amazonUsage = status?.amazon.flatMap { $0.configured ? $0.usageLine : nil }
    }
}

private struct WordsWire: Encodable {
    let name = MRayWording.name
    let row = MRayWording.row
    let checking = MRayWording.checking
    let connected = MRayWording.connected
    let offNote = MRayWording.offNote
    let finding = MRayWording.finding
}
