import Foundation
import MarqueeCore

/// The performer page: who the person is, their titles and their photos, all decided by Core's `PersonPage`. As with
/// M-Ray, Core pushes and Kotlin only asks, so `person.next` is held until the page has something newer than the caller
/// has seen. No token is part of a reply.
enum PersonCalls {
    static func handles(_ name: String) -> Bool { name.hasPrefix("person.") }

    static func handle(_ name: String, _ payload: Data, on methods: Methods) async throws -> Data {
        try await handle(
            name, payload, library: methods.library(for:), pages: .shared, clients: .shared, hub: .shared,
            transport: OkHttpTransport.shared
        )
    }

    static func handle(
        _ name: String, _ payload: Data, library: (ServerCall) throws -> PlexLibrary, pages: PersonPages,
        clients: SeerrClients, hub: MRayHub, transport: any PlexTransport, clock: MRayClock = .steady()
    ) async throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        switch name {
        case "person.open":
            let call = try read(OpenCall.self)
            let page = PersonPage(
                call.subject.core, library: try library(read(ServerCall.self)),
                seerr: try call.seerr.map { try clients.slot(for: $0, transport: transport).client },
                mray: { await hub.settings }, transport: OriginRestrictedTransport(upstream: transport), clock: clock
            )
            let id = await pages.open(page)
            // A caller that left meanwhile never learns the number, so nobody else would close the page.
            if Task.isCancelled {
                await pages.close(id)
                throw CancellationError()
            }
            return try Reply.ok(Opened(id: id))
        case "person.next":
            let call = try read(NextCall.self)
            return try Reply.ok(try await pages.page(call.id).next(after: call.seen))
        case "person.gallery":
            let call = try read(GalleryCall.self)
            await pages.find(call.id)?.page.setGalleryOpen(call.open)
            return try Reply.ok(Empty())
        case "person.reload":
            await pages.find(try read(IDCall.self).id)?.page.reload()
            return try Reply.ok(Empty())
        case "person.close":
            await pages.close(try read(IDCall.self).id)
            return try Reply.ok(Empty())
        default:
            throw BridgeError.unknownMethod(name)
        }
    }

    private struct OpenCall: Decodable {
        let subject: Subject
        /// Nil while Seerr is off: the page then has no facts, biography or other titles.
        let seerr: SeerrLink?
    }

    private struct Subject: Decodable {
        let name: String
        let portrait: String?
        let tmdbID: Int?
        let plexPersonID: String?
        let character: String?
        /// The Plex title whose cast listed the person.
        let title: PlexMetadata?

        var core: PersonSubject {
            PersonSubject(
                name: name, portrait: portrait, tmdbID: tmdbID, plexPersonID: plexPersonID, character: character,
                plexTitle: title.flatMap(PersonSubject.PlexTitle.init)
            )
        }
    }

    private struct NextCall: Decodable {
        let id: String
        let seen: Int
    }

    private struct GalleryCall: Decodable {
        let id: String
        let open: Bool
    }

    private struct IDCall: Decodable {
        let id: String
    }

    private struct Opened: Encodable {
        let id: String
    }
}

/// The person pages that are open.
actor PersonPages {
    static let shared = PersonPages()

    private var open: [String: OpenPersonPage] = [:]

    func open(_ page: PersonPage) async -> String {
        let id = UUID().uuidString
        let opened = OpenPersonPage(page)
        open[id] = opened
        await opened.start()
        return id
    }

    func find(_ id: String) -> OpenPersonPage? { open[id] }

    func page(_ id: String) throws -> OpenPersonPage {
        guard let page = open[id] else { throw CancellationError() }
        return page
    }

    func close(_ id: String) async {
        await open.removeValue(forKey: id)?.stop()
    }
}

/// One open page and what it has published, numbered.
actor OpenPersonPage {
    nonisolated let page: PersonPage
    private var revision = 0
    private var closed = false
    private var work: [Task<Void, Never>] = []
    private var waiting: [UUID: CheckedContinuation<Void, Never>] = [:]

    init(_ page: PersonPage) {
        self.page = page
    }

    func start() {
        work = [
            Task { [page] in await page.run() },
            Task { [page] in for await _ in page.pages { changed() } },
            Task { [page] in for await _ in page.galleries { changed() } },
        ]
    }

    /// Ends the page's work, the photo polling included, and lets go of whoever waits.
    func stop() {
        closed = true
        work.forEach { $0.cancel() }
        work = []
        resume()
    }

    /// The page once it is newer than `seen`, waiting for it if need be.
    func next(after seen: Int) async throws -> PersonPageWire {
        while revision == seen, !closed {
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
        guard !closed else { throw CancellationError() }
        // Numbered before it is read: a change that lands in between is a newer state, never a lost one.
        let number = revision
        return PersonPageWire(
            revision: number, page: await page.state, library: await page.libraryItems, others: await page.otherTitles,
            photos: await page.photos
        )
    }

    private func changed() {
        revision += 1
        resume()
    }

    private func resume() {
        let ready = waiting.values
        waiting = [:]
        ready.forEach { $0.resume() }
    }

    private func release(_ id: UUID) {
        waiting.removeValue(forKey: id)?.resume()
    }
}

struct PersonPageWire: Encodable {
    let revision: Int
    let name: String
    let portrait: String?
    let tmdbID: Int?
    let facts: [String]
    let biography: [String]
    let library: [ItemWire]
    let others: [SeerrTitleWire]
    let isLoading: Bool
    let libraryFailed: Bool
    let photos: [PersonPhoto]
    let isBuilding: Bool
    let biographySource = PersonWording.biographySource
    let libraryHeading = PersonWording.libraryHeading
    let otherHeading = PersonWording.otherHeading

    init(revision: Int, page: PersonPageState, library: [PlexMetadata], others: [SeerrTitle], photos: PersonPhotosState) {
        self.revision = revision
        name = page.name
        portrait = page.portrait
        tmdbID = page.tmdbID
        facts = page.facts
        biography = page.biography
        self.library = library.map(ItemWire.init)
        self.others = others.map(SeerrTitleWire.init)
        isLoading = page.isLoading
        libraryFailed = page.libraryFailed
        self.photos = photos.photos
        isBuilding = photos.isBuilding
    }
}
