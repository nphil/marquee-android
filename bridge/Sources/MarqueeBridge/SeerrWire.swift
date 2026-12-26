import Foundation
import MarqueeCore

// The shapes Kotlin reads and writes for the Seerr calls. Core's own types are not Codable, and the badge,
// season and request rules stay here, in Core, so the wire carries their answers rather than their inputs.

struct SeerrBadgeWire: Encodable {
    let name: String
    let title: String

    init(_ badge: SeerrBadge) {
        name = String(describing: badge)
        title = badge.title
    }
}

struct SeerrTitleWire: Encodable {
    let id: String
    let kind: String
    let tmdbID: Int
    let name: String
    let year: Int?
    let posterPath: String?
    let backdropPath: String?
    let overview: String
    let badge: SeerrBadgeWire?
    /// A film in the profile's plex.tv watch history; only the Discover calls ask.
    let watched: Bool?

    init(_ title: SeerrTitle) {
        self.init(title, history: nil)
    }

    init(_ title: SeerrTitle, history: Set<WatchedMovie>?) {
        watched = history.map { title.kind == .movie && $0.contains(WatchedMovie(name: title.name, year: title.year)) }
        id = title.id
        kind = title.kind.rawValue
        tmdbID = title.tmdbID
        name = title.name
        year = title.year
        posterPath = title.posterPath
        backdropPath = title.backdropPath
        overview = title.overview
        badge = title.badge.map(SeerrBadgeWire.init)
    }
}

struct SeerrPageWire: Encodable {
    let titles: [SeerrTitleWire]
    let page: Int
    let totalPages: Int

    init(_ page: SeerrTitlePage, history: Set<WatchedMovie>? = nil) {
        titles = page.titles.map { SeerrTitleWire($0, history: history) }
        self.page = page.page
        totalPages = page.totalPages
    }
}

struct SeerrUserWire: Encodable {
    let id: Int
    let name: String

    init(_ user: SeerrUser) {
        id = user.id
        name = user.name
    }
}

struct SeerrSettingsWire: Encodable {
    let movie4KEnabled: Bool
    let series4KEnabled: Bool
    let partialRequestsEnabled: Bool
    let specialEpisodesEnabled: Bool

    init(_ settings: SeerrServerSettings) {
        movie4KEnabled = settings.movie4KEnabled
        series4KEnabled = settings.series4KEnabled
        partialRequestsEnabled = settings.partialRequestsEnabled
        specialEpisodesEnabled = settings.specialEpisodesEnabled
    }
}

struct SeerrGenreWire: Encodable {
    let id: Int
    let name: String
    let backdropPath: String?

    init(_ genre: SeerrGenre) {
        id = genre.id
        name = genre.name
        backdropPath = genre.backdropPath
    }
}

struct SeerrNamedWire: Encodable {
    let code: String
    let name: String
}

struct SeerrProviderWire: Encodable {
    let id: Int
    let name: String
}

struct SeerrSeasonWire: Encodable {
    let number: Int
    let name: String
    let episodeCount: Int
    /// Why the season cannot be requested now; nil when it can.
    let badge: SeerrBadgeWire?
}

/// A request on My Requests, with its title.
struct SeerrRequestWire: Encodable {
    let id: Int
    let kind: String
    let tmdbID: Int?
    let is4K: Bool
    let seasons: [Int]
    let requesterName: String?
    /// Seconds since 1970.
    let createdAt: Double?
    let badge: SeerrBadgeWire?
    let title: SeerrTitleWire?

    init(_ item: SeerrRequestItem) {
        id = item.request.id
        kind = item.request.kind.rawValue
        tmdbID = item.request.tmdbID
        is4K = item.request.is4K
        seasons = item.request.seasons
        requesterName = item.request.requesterName
        createdAt = item.request.createdAt?.timeIntervalSince1970
        badge = item.request.badge.map(SeerrBadgeWire.init)
        title = item.title.map(SeerrTitleWire.init)
    }
}

/// What the title page says about one quality: the badge, and while a request is open when it was made, and by whom if by another account.
struct SeerrStatusWire: Encodable {
    let badge: SeerrBadgeWire
    let requestedBy: String?
    /// When the open request was made, in seconds since 1970.
    let requestedAt: Double?
}

/// The Plex item Seerr links a title to; `confirmed` when the link names the signed-in server.
struct SeerrPlexLinkWire: Encodable {
    let ratingKey: String
    let confirmed: Bool

    init?(_ link: SeerrPlexLink?) {
        switch link {
        case .item(let key)?: (ratingKey, confirmed) = (key, true)
        case .unconfirmed(let key)?: (ratingKey, confirmed) = (key, false)
        case nil: return nil
        }
    }
}

/// A title page: Seerr's details with the account's rules applied, so Kotlin shows them as they are.
struct SeerrTitlePageWire: Encodable {
    let title: SeerrTitleWire
    let tagline: String?
    let genres: [String]
    let runtime: Int?
    let seasons: [SeerrSeasonWire]
    let status: SeerrStatusWire?
    let status4K: SeerrStatusWire?
    let canRequest: Bool
    let canRequest4K: Bool
    /// Core's words for the Request button; nil when there is nothing to request.
    let requestLabel: String?
    let seasonChoices: [SeerrSeasonWire]
    let seasonChoices4K: [SeerrSeasonWire]
    let partialRequests: Bool
    let watchlistAddRequests: Bool
    /// Seerr calls the title available: `seerr.find` gets the library's item for it.
    let inPlex: Bool
    let plexLink: SeerrPlexLinkWire?
    let trailers: [TrailerVideoWire]

    init(_ details: SeerrDetails, user: SeerrUser, settings: SeerrServerSettings, pulsarr: Bool, serverID: String?) {
        let media = details.title.media
        title = SeerrTitleWire(details.title)
        tagline = details.tagline
        genres = details.genres
        runtime = details.runtime
        seasons = details.seasons.map { SeerrSeasonWire(number: $0.number, name: $0.name, episodeCount: $0.episodeCount, badge: nil) }
        status = Self.status(media, is4K: false, user: user)
        status4K = Self.status(media, is4K: true, user: user)
        canRequest = details.canRequest(is4K: false, user: user, settings: settings)
        canRequest4K = details.canRequest(is4K: true, user: user, settings: settings)
        requestLabel = details.requestLabel(user: user, settings: settings)
        seasonChoices = Self.choices(details, is4K: false, settings: settings)
        seasonChoices4K = Self.choices(details, is4K: true, settings: settings)
        partialRequests = settings.partialRequestsEnabled
        watchlistAddRequests = details.watchlistAddRequests(user: user, pulsarr: pulsarr)
        inPlex = media?.isAvailable ?? false
        plexLink = SeerrPlexLinkWire(media?.plexLink(serverID: serverID))
        trailers = details.trailers.map(TrailerVideoWire.init)
    }

    private static func status(_ media: SeerrMedia?, is4K: Bool, user: SeerrUser) -> SeerrStatusWire? {
        guard let media, let badge = media.badge(is4K: is4K) else { return nil }
        let request = media.openRequest(is4K: is4K)
        return SeerrStatusWire(
            badge: SeerrBadgeWire(badge), requestedBy: request?.requesterName.flatMap { $0 == user.name ? nil : $0 },
            requestedAt: request?.createdAt?.timeIntervalSince1970
        )
    }

    private static func choices(_ details: SeerrDetails, is4K: Bool, settings: SeerrServerSettings) -> [SeerrSeasonWire] {
        details.seasonChoices(is4K: is4K, settings: settings).map {
            SeerrSeasonWire(
                number: $0.season.number, name: $0.season.name, episodeCount: $0.season.episodeCount,
                badge: $0.badge.map(SeerrBadgeWire.init)
            )
        }
    }
}

// MARK: Browsing

/// The Discover rows in order, fixed by Core and sent without asking Seerr.
struct SeerrCatalogueWire: Encodable {
    struct Row: Encodable {
        let id: String
        let title: String
        /// The shelf a row loads, or nil for a row of genre cards.
        let shelf: String?
        /// The kind a row of genre cards is for.
        let genres: String?
        /// The choice its heading opens the full list of; nil for Trending, which mixes the kinds.
        let filter: FilterWire?
    }

    let rows: [Row]

    init() {
        rows = SeerrDiscoverRow.all.map { row in
            switch row {
            case .shelf(let shelf):
                Row(id: row.id, title: row.title, shelf: shelf.rawValue, genres: nil, filter: shelf.filter.map(FilterWire.init))
            case .genres(let kind):
                Row(id: row.id, title: row.title, shelf: nil, genres: kind.rawValue, filter: FilterWire(DiscoverFilter(kind: kind)))
            }
        }
    }
}
