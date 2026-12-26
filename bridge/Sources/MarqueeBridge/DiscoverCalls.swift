import Foundation
import MarqueeCore
import Synchronization

/// The calls behind Search, Refine, Moods, the Discover pages and the title page, and the connection tests of NZBGet
/// and MDBList. A call names every service it may ask; one that is off is left out of the payload, so nothing can
/// reach it. Calls that ask Seerr answer `{value, session?}` as `SeerrCalls` does.
///
/// Themes and MDBList scores are unknown to Plex, so for those a choice is read from Seerr's pages with
/// `discover.scan`: one call per run of pages, and Kotlin decides how far to read.
enum DiscoverCalls {
    private static let settings: Set<String> = ["nzbget.address", "nzbget.status", "mdblist.account", "mdblist.forget"]

    static func handles(_ method: String) -> Bool {
        method.hasPrefix("discover.") || settings.contains(method)
    }

    static func handle(_ method: String, _ payload: Data, on methods: Methods) async throws -> Data {
        let services = DiscoverServices(
            library: { try methods.library(for: $0) }, account: { try methods.account(token: $0) },
            transport: OkHttpTransport.shared, clients: .shared, lists: .shared, histories: .shared
        )
        return try await handle(method, payload, using: services)
    }

    static func handle(_ method: String, _ payload: Data, using services: DiscoverServices) async throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        switch method {
        case "discover.catalogue":
            let call = try read(CatalogueCall.self)
            return try Reply.ok(DiscoverCatalogueWire(seerr: call.seerr, mdblist: call.mdblist))
        case "discover.library":
            return try await narrowed(read(LibraryCall.self), in: services.library(read(ServerCall.self)))
        case "discover.tmdb":
            let ids = try await services.library(read(ServerCall.self)).externalIDs(read(ItemCall.self).ratingKey)
            return try Reply.ok(Identity(tmdbID: DiscoverTheme.tmdbID(inExternalIDs: ids)))
        case "nzbget.address":
            return try Reply.ok(ServiceCheck(read(NZBGetLink.self).parsed.map(\.address)))
        case "nzbget.status":
            let config = try read(NZBGetLink.self).parsed.get()
            do {
                return try Reply.ok(ServiceCheck(version: try await NZBGetClient(config: config, transport: services.transport).version()))
            } catch let error as NZBGetError {
                return try Reply.ok(ServiceCheck(problem: String(describing: error)))
            }
        case "mdblist.account":
            let link = try read(MDBListLink.self)
            guard MDBListClient.isKey(link.key) else { return try Reply.ok(MDBListCheck(problem: MDBListError.badKey)) }
            do {
                return try Reply.ok(MDBListCheck(try await services.lists.client(for: link, transport: services.transport).account()))
            } catch let error as MDBListError {
                return try Reply.ok(MDBListCheck(problem: error))
            }
        case "mdblist.forget":
            let link = try read(MDBListLink.self)
            await services.lists.client(for: link, transport: services.transport).forget()
            services.lists.drop()
            return try Reply.ok(Empty())
        default:
            return try await seerr(method, payload, using: services)
        }
    }

    /// The calls that ask Seerr.
    private static func seerr(_ method: String, _ payload: Data, using services: DiscoverServices) async throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        let base = try read(SeerrCall.self)
        let slot = try services.clients.slot(for: base.seerr, transport: services.transport)
        let client = slot.client
        let scores = base.mdblist.map { services.lists.client(for: $0, transport: services.transport) }

        /// Titles with whether the profile's plex.tv history has them.
        func wire(_ page: SeerrTitlePage) async -> SeerrPageWire {
            SeerrPageWire(page, history: await watched(base.history, using: services))
        }

        switch method {
        case "discover.themes":
            return try slot.reply(await client.themes(matching: read(TextCall.self).text).map(ThemeWire.init))
        case "discover.trending":
            let call = try read(TrendingCall.self)
            return try slot.reply(await wire(client.trending(page: call.page, realFilmsOnly: call.realFilmsOnly)))
        case "discover.scores":
            let call = try read(ScoresCall.self)
            return try slot.reply(await titleScores(call, from: client, or: scores))
        case "discover.page":
            let call = try read(FilterCall.self)
            return try slot.reply(await wire(client.discover(call.filter.core, sort: call.order, page: call.page, scores: scores)))
        case "discover.more":
            let call = try read(FilterCall.self)
            return try slot.reply(await wire(client.moreToDownload(call.filter.core, sort: call.order, page: call.page, scores: scores)))
        case "discover.moreMatching":
            let call = try read(MatchingCall.self)
            return try slot.reply(await wire(client.moreToDownload(search: call.text, kind: call.kind, page: call.page)))
        case "discover.similar":
            let call = try read(TitleCall.self)
            return try slot.reply(await wire(client.similar(call.kind, tmdbID: call.tmdbID, page: call.page ?? 1)))
        case "discover.scan":
            let call = try read(ScanCall.self)
            let library = try services.library(read(ServerCall.self))
            async let history = watched(base.history, using: services)
            let pages = try await DiscoverScan.pages(
                call.first...max(call.first, call.last), of: call.filter.core, sort: call.order, sectionKey: call.section,
                seerr: client, library: library, scores: scores
            )
            return try await slot.reply(DiscoverScanWire(pages, history: history))
        case "discover.title":
            let call = try read(TitleCall.self)
            async let page = client.titlePageDetails(call.kind, tmdbID: call.tmdbID, scores: scores)
            async let user = client.me()
            async let settings = client.serverSettings()
            return try slot.reply(await DiscoverTitleWire(
                page, user: user, settings: settings, pulsarr: call.pulsarr ?? false, serverID: call.serverID
            ))
        case "discover.status":
            let call = try read(StatusCall.self)
            let reports = try await call.monitor(seerr: client, services.transport).check(call.subjects.map(\.core))
            // A round Kotlin gave up on answers with whatever titles it reached, which reads as the rest being gone.
            try Task.checkCancellation()
            return try slot.reply(reports.map(StatusWire.init))
        case "discover.anotherCopy":
            let call = try read(StatusCall.self)
            let monitor = try call.monitor(seerr: client, services.transport)
            // Looked up again rather than named by Kotlin: the download the page showed may have been dealt with since.
            for report in await monitor.check(call.subjects.map(\.core)) { try await monitor.lookForAnotherCopy(of: report) }
            return try slot.reply(Empty())
        default:
            throw BridgeError.unknownMethod(method)
        }
    }

    /// MDBList answers for many titles at once. Without it Seerr is asked title by title, so Kotlin names only the
    /// posters on screen.
    private static func titleScores(_ call: ScoresCall, from client: SeerrClient, or list: MDBListClient?) async throws -> [TitleScoresWire] {
        if let list { return try await list.scores(call.kind, tmdbIDs: call.tmdbIDs).map { TitleScoresWire(tmdbID: $0.key, $0.value) } }
        return try await withThrowingTaskGroup(of: TitleScoresWire.self) { group in
            for id in call.tmdbIDs {
                group.addTask { TitleScoresWire(tmdbID: id, try await client.scores(call.kind, tmdbID: id)) }
            }
            return try await group.reduce(into: []) { $0.append($1) }
        }
    }

    /// One page of a library narrowed by a choice.
    private static func narrowed(_ call: LibraryCall, in library: PlexLibrary) async throws -> Data {
        let filter = call.filter.core
        var base = SectionQuery(
            type: filter.kind == .movie ? .movie : .show, sort: SectionQuery.Sort(rawValue: call.sort) ?? .title,
            reversed: call.reversed ?? false
        )
        if let title = call.genre {
            guard let genre = try await library.genres(in: call.section).first(where: { $0.title == title }) else {
                return try Reply.ok(PageWire(PlexPage(items: [], totalSize: 0)))
            }
            base.genre = genre
        }
        let narrowing = try await library.narrowing(in: call.section, base: base, by: filter)
        guard !narrowing.matchesNothing else { return try Reply.ok(PageWire(PlexPage(items: [], totalSize: 0))) }
        return try Reply.ok(PageWire(try await library.items(
            in: call.section, query: narrowing.query, start: call.start, size: call.size ?? 60
        )))
    }

    /// The profile's watched films. A slow first read is not waited for past `WatchHistories.wait`; later pages have it.
    private static func watched(_ link: HistoryLink?, using services: DiscoverServices) async -> Set<WatchedMovie> {
        guard let link, let http = try? services.account(link.token) else { return [] }
        return await services.histories.movies(link, http: http)
    }

    private struct SeerrCall: Decodable {
        let seerr: SeerrLink
        let mdblist: MDBListLink?
        let history: HistoryLink?
    }

    private struct CatalogueCall: Decodable {
        let seerr: Bool
        let mdblist: Bool
    }

    private struct LibraryCall: Decodable {
        let section: String
        let filter: FilterWire
        /// A genre by the title this library has for it.
        let genre: String?
        /// A `SectionQuery.Sort` raw value.
        let sort: String
        let reversed: Bool?
        let start: Int
        let size: Int?
    }

    private struct ItemCall: Decodable {
        let ratingKey: String
    }

    private struct Identity: Encodable {
        let tmdbID: Int?
    }

    private struct ScoresCall: Decodable {
        let kind: SeerrMediaKind
        let tmdbIDs: [Int]
    }

    private struct TrendingCall: Decodable {
        let page: Int
        let realFilmsOnly: Bool
    }

    private struct TextCall: Decodable {
        let text: String
    }

    private struct FilterCall: Decodable {
        let filter: FilterWire
        let sort: String
        let page: Int

        var order: DiscoverSort { DiscoverSort(wire: sort) }
    }

    private struct MatchingCall: Decodable {
        let text: String
        let kind: SeerrMediaKind
        let page: Int
    }

    private struct TitleCall: Decodable {
        let kind: SeerrMediaKind
        let tmdbID: Int
        let page: Int?
        let pulsarr: Bool?
        let serverID: String?
    }

    private struct ScanCall: Decodable {
        let filter: FilterWire
        let sort: String
        /// Keeps the owned titles of one library; nil takes every library's.
        let section: String?
        let first: Int
        let last: Int

        var order: DiscoverSort { DiscoverSort(wire: sort) }
    }

    private struct StatusCall: Decodable {
        let subjects: [SubjectWire]
        let radarr: ArrLinkWire?
        let sonarr: ArrLinkWire?
        let nzbget: NZBGetLink?

        func monitor(seerr: SeerrClient, _ transport: any PlexTransport) throws -> RequestMonitor {
            RequestMonitor(
                seerr: seerr, radarr: try radarr?.client(.radarr, transport), sonarr: try sonarr?.client(.sonarr, transport),
                nzbget: try nzbget.map { NZBGetClient(config: try $0.parsed.get(), transport: transport) }
            )
        }
    }
}

/// What the Discover calls reach.
struct DiscoverServices: Sendable {
    let library: @Sendable (ServerCall) throws -> PlexLibrary
    /// plex.tv as the account of a token, for the watch history.
    let account: @Sendable (String) throws -> PlexHTTPClient
    let transport: any PlexTransport
    let clients: SeerrClients
    let lists: MDBListClients
    let histories: WatchHistories
}

/// The MDBList client in use, one per key: it holds the scores and the day's count of calls.
final class MDBListClients: Sendable {
    static let shared = MDBListClients()

    private let held = Mutex<(link: MDBListLink, client: MDBListClient)?>(nil)

    func client(for link: MDBListLink, transport: any PlexTransport) -> MDBListClient {
        held.withLock { held in
            if let held, held.link == link { return held.client }
            let client = MDBListClient(
                apiKey: link.key, userAgent: link.userAgent, cache: link.cache.map { URL(fileURLWithPath: $0) }, transport: transport
            )
            held = (link, client)
            return client
        }
    }

    func drop() {
        held.withLock { $0 = nil }
    }
}

/// Each profile's watched films, read once and kept for an hour. A failed read is tried again after a minute.
actor WatchHistories {
    static let shared = WatchHistories()
    private static let keep: Duration = .seconds(3600)
    private static let retry: Duration = .seconds(60)
    private static let wait: Duration = .milliseconds(1500)

    private struct Entry {
        let read: Task<Set<WatchedMovie>, Never>
        var expires: ContinuousClock.Instant
        var movies: Set<WatchedMovie>?
    }

    private var entries: [String: Entry] = [:]

    func movies(_ link: HistoryLink, http: PlexHTTPClient) async -> Set<WatchedMovie> {
        let entry = entry(link, http: http)
        if let movies = entry.movies { return movies }
        // A stream, not a task group: a group would wait for the read it gave up on.
        let (answers, answer) = AsyncStream.makeStream(of: Set<WatchedMovie>.self)
        Task {
            answer.yield(await entry.read.value)
            answer.finish()
        }
        let limit = Task {
            try await Task.sleep(for: Self.wait)
            answer.finish()
        }
        defer { limit.cancel() }
        for await movies in answers { return movies }
        return []
    }

    private func entry(_ link: HistoryLink, http: PlexHTTPClient) -> Entry {
        if let entry = entries[link.profile], entry.expires > .now { return entry }
        let entry = Entry(
            read: Task {
                let movies = try? await PlexWatchHistory(http: http, userID: link.profile).movies()
                finished(link.profile, movies)
                return movies ?? []
            },
            expires: .now + Self.keep
        )
        entries[link.profile] = entry
        return entry
    }

    private func finished(_ profile: String, _ movies: Set<WatchedMovie>?) {
        entries[profile]?.movies = movies ?? []
        if movies == nil { entries[profile]?.expires = .now + Self.retry }
    }
}
