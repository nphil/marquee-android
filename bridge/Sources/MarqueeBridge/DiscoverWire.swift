import Foundation
import MarqueeCore

// The JSON shapes of the calls in `DiscoverCalls`. Kotlin mirrors them in DiscoverModels.kt.

struct ThemeWire: Codable {
    let id: Int
    let name: String
    /// Whether it is one of Core's own themes; the others come from TMDB's keywords.
    var catalogued: Bool?
    var related: [Int]?

    init(_ theme: DiscoverTheme) {
        id = theme.keywordID
        name = theme.name
        catalogued = theme.family != nil
        related = theme.related
    }

    var core: DiscoverTheme {
        DiscoverTheme.catalogued(id) ?? DiscoverTheme(keywordID: id, name: name, related: related ?? [])
    }
}

struct YearsWire: Codable {
    let from: Int?
    let to: Int?
}

struct RatingWire: Codable {
    let source: String
    let minimum: Double
}

struct StreamingWire: Codable {
    let provider: Int
    let name: String
    let region: String
}

/// A Refine choice, both ways: Kotlin keeps it as the page's state and sends it back for each read.
struct FilterWire: Codable {
    let kind: SeerrMediaKind
    var genres: [Int]?
    var excludedGenres: [Int]?
    var years: YearsWire?
    var themes: [ThemeWire]?
    var ratings: [RatingWire]?
    var language: String?
    var length: String?
    var streaming: StreamingWire?
    var upcoming: Bool?
    var hideWatched: Bool?
    var realFilmsOnly: Bool?

    init(_ filter: DiscoverFilter) {
        kind = filter.kind
        genres = filter.genres
        excludedGenres = filter.excludedGenres
        years = filter.years.map { YearsWire(from: $0.from, to: $0.to) }
        themes = filter.themes.map(ThemeWire.init)
        ratings = filter.ratings.map { RatingWire(source: $0.source.rawValue, minimum: $0.minimum) }
        language = filter.language
        length = filter.length.map { String(describing: $0) }
        streaming = filter.streaming.map { StreamingWire(provider: $0.provider, name: $0.name, region: $0.region) }
        upcoming = filter.upcoming
        hideWatched = filter.hideWatched
        realFilmsOnly = filter.realFilmsOnly
    }

    var core: DiscoverFilter {
        DiscoverFilter(
            kind: kind, genres: genres ?? [], excludedGenres: excludedGenres ?? [],
            years: years.map { YearRange(from: $0.from, to: $0.to) }, themes: (themes ?? []).map(\.core),
            ratings: (ratings ?? []).compactMap { floor in
                RatingSource(rawValue: floor.source).map { RatingFloor(source: $0, minimum: floor.minimum) }
            },
            language: language, length: length.flatMap { name in MovieLength.allCases.first { String(describing: $0) == name } },
            streaming: streaming.map { SeerrStreaming(provider: $0.provider, region: $0.region, name: $0.name) },
            upcoming: upcoming ?? false, hideWatched: hideWatched ?? true, realFilmsOnly: realFilmsOnly ?? true
        )
    }
}

extension DiscoverSort {
    init(wire name: String) {
        self = Self.allCases.first { String(describing: $0) == name } ?? .popular
    }
}

/// What Core fixes about finding titles and sends without asking anything: moods, themes and Refine's choices.
struct DiscoverCatalogueWire: Encodable {
    struct Named: Encodable {
        let id: String
        let title: String
    }

    struct Mood: Encodable {
        let name: String
        let movie: FilterWire
        let tv: FilterWire
        /// What to say where the library cannot follow all of it; nil when it can.
        let movieNote: String?
        let tvNote: String?
        /// Whether the library can be narrowed by any of it.
        let narrowsMovies: Bool
        let narrowsSeries: Bool
    }

    struct MoodFamily: Encodable {
        let title: String
        let moods: [Mood]
    }

    struct ThemeFamily: Encodable {
        let title: String
        let themes: [ThemeWire]
    }

    struct Rating: Encodable {
        struct Choice: Encodable {
            let minimum: Double
            let title: String
        }

        let source: String
        let title: String
        let choices: [Choice]
    }

    struct Genre: Encodable {
        let id: Int
        let title: String

        init(_ genre: DiscoverGenre) {
            id = genre.id
            title = genre.title
        }
    }

    let moods: [MoodFamily]
    let themes: [ThemeFamily]
    let movieGenres = DiscoverGenre.all(for: .movie).map(Genre.init)
    let seriesGenres = DiscoverGenre.all(for: .tv).map(Genre.init)
    let sorts: [Named]
    let lengths: [Named]
    let movieRatings: [Rating]
    let seriesRatings: [Rating]
    /// This year and the four before it, by the device's calendar.
    let thisYear: YearsWire
    let lastFiveYears: YearsWire

    init(seerr: Bool, mdblist: Bool) {
        moods = DiscoverMood.families.map { family in
            MoodFamily(title: family.family.title, moods: family.moods.map { mood in
                Mood(
                    name: mood.name, movie: FilterWire(mood.filter(for: .movie)), tv: FilterWire(mood.filter(for: .tv)),
                    movieNote: mood.libraryNote(for: .movie, seerr: seerr), tvNote: mood.libraryNote(for: .tv, seerr: seerr),
                    narrowsMovies: mood.narrowsLibrary(for: .movie, seerr: seerr), narrowsSeries: mood.narrowsLibrary(for: .tv, seerr: seerr)
                )
            })
        }
        themes = DiscoverTheme.Family.allCases.compactMap { family in
            family.themes.isEmpty ? nil : ThemeFamily(title: family.title, themes: family.themes.map(ThemeWire.init))
        }
        sorts = DiscoverSort.allCases.map { Named(id: String(describing: $0), title: $0.title) }
        lengths = MovieLength.allCases.map { Named(id: String(describing: $0), title: $0.title) }
        movieRatings = Self.ratings(.movie, mdblist: mdblist)
        seriesRatings = Self.ratings(.tv, mdblist: mdblist)
        thisYear = YearsWire(from: YearRange.thisYear().from, to: YearRange.thisYear().to)
        lastFiveYears = YearsWire(from: YearRange.lastFiveYears().from, to: YearRange.lastFiveYears().to)
    }

    private static func ratings(_ kind: SeerrMediaKind, mdblist: Bool) -> [Rating] {
        DiscoverFilter.ratingSources(for: kind, mdblist: mdblist).map { source in
            Rating(source: source.rawValue, title: source.title, choices: source.choices.map {
                Rating.Choice(minimum: $0, title: RatingFloor(source: source, minimum: $0).title)
            })
        }
    }
}

struct DiscoverScanWire: Encodable {
    struct Owned: Encodable {
        let tmdbID: Int
        let item: ItemWire
    }

    let library: [Owned]
    let more: [SeerrTitleWire]
    let totalPages: Int

    init(_ pages: DiscoverScanPages, history: Set<WatchedMovie>) {
        library = zip(pages.libraryTMDBIDs, pages.library).map { Owned(tmdbID: $0, item: ItemWire($1)) }
        more = pages.more.map { SeerrTitleWire($0, history: history) }
        totalPages = pages.totalPages
    }
}

struct TitleScoresWire: Encodable {
    let tmdbID: Int
    let tmdb: Double?
    let imdb: Double?
    let critics: Int?
    let audience: Int?
    let metacritic: Int?

    init(tmdbID: Int, _ scores: TitleScores) {
        self.tmdbID = tmdbID
        tmdb = scores.tmdb
        imdb = scores.imdb
        critics = scores.rottenTomatoes
        audience = scores.rottenAudience
        metacritic = scores.metacritic
    }
}

/// The title page: the request rules as `SeerrTitlePageWire` has them, with scores, themes and cast.
struct DiscoverTitleWire: Encodable {
    struct Cast: Encodable {
        let tmdbID: Int
        let name: String
        let role: String?
        let photo: String?
    }

    let page: SeerrTitlePageWire
    let scores: TitleScoresWire
    let themes: [ThemeWire]
    let cast: [Cast]
    let directors: [String]
    /// `YYYY-MM-DD`.
    let releaseDate: String?

    init(_ page: TitlePageDetails, user: SeerrUser, settings: SeerrServerSettings, pulsarr: Bool, serverID: String?) {
        self.page = SeerrTitlePageWire(page.details, user: user, settings: settings, pulsarr: pulsarr, serverID: serverID)
        scores = TitleScoresWire(tmdbID: page.details.title.tmdbID, page.ratings)
        themes = page.themes.map(ThemeWire.init)
        cast = page.cast.map { Cast(tmdbID: $0.tmdbID, name: $0.name, role: $0.character, photo: $0.profilePath) }
        directors = page.directors
        releaseDate = page.details.title.releaseDate
    }
}

// MARK: Request status

struct SubjectWire: Codable {
    let kind: SeerrMediaKind
    let tmdbID: Int

    var core: RequestSubject { RequestSubject(kind: kind, tmdbID: tmdbID) }
}

/// How a request stands. `state` is `RequestStatus`'s case; the rest is only what the services said.
struct StatusWire: Encodable {
    /// `RequestStep`'s kind and state by their case names.
    struct Step: Encodable {
        let kind: String
        let state: String
    }

    /// The download that needs attention.
    struct Problem: Encodable {
        let isImport: Bool
        let quality: String?
        let bytesTotal: Int64?
    }

    let kind: SeerrMediaKind
    let tmdbID: Int
    let state: String
    let title: String
    /// `waitingForRelease`: the release; `searching`: the last search. Seconds since 1970.
    var date: Double?
    var app: String?
    var reason: String?
    var have: Int?
    var total: Int?
    var download: DownloadWire?
    /// Radarr or Sonarr is set up and did not answer.
    let unreachable: String?
    let steps: [Step]
    let problem: Problem?

    init(_ report: RequestReport) {
        kind = report.subject.kind
        tmdbID = report.subject.tmdbID
        title = report.status.title
        unreachable = report.unreachable?.appName
        steps = report.status.steps(isImport: report.problem?.isImport ?? false).map {
            Step(kind: String(describing: $0.kind), state: String(describing: $0.state))
        }
        problem = report.problem.map { Problem(isImport: $0.isImport, quality: $0.quality, bytesTotal: $0.bytesTotal) }
        switch report.status {
        case .notRequested: state = "notRequested"
        case .awaitingApproval: state = "awaitingApproval"
        case .declined: state = "declined"
        case .requested: state = "requested"
        case .waitingForRelease(let release):
            state = "waitingForRelease"
            date = release?.timeIntervalSince1970
        case .searching(let last):
            state = "searching"
            date = last.timeIntervalSince1970
        case .downloading(let progress):
            state = "downloading"
            download = DownloadWire(progress)
        case .needsAttention(let app, let reason):
            state = "needsAttention"
            self.app = app.appName
            self.reason = reason
        case .partlyAvailable(let have, let total):
            state = "partlyAvailable"
            self.have = have
            self.total = total
        case .available: state = "available"
        }
    }
}

struct DownloadWire: Encodable {
    let phase: String
    let percent: Int?
    let bytesTotal: Int64?
    let bytesLeft: Int64?
    let secondsLeft: Double?
    let bytesPerSecond: Int64?
    let health: Int?
    let quality: String?

    init(_ progress: DownloadProgress) {
        phase = String(describing: progress.phase)
        percent = progress.percent
        bytesTotal = progress.bytesTotal
        bytesLeft = progress.bytesLeft
        secondsLeft = progress.secondsLeft
        bytesPerSecond = progress.bytesPerSecond
        health = progress.health
        quality = progress.quality
    }
}

// MARK: The services a call may ask

struct ArrLinkWire: Decodable {
    let address: String
    let key: String

    func client(_ kind: ArrKind, _ transport: any PlexTransport) throws -> ArrClient {
        ArrClient(kind: kind, config: try ArrConfig.parse(address: address, key: key).get(), transport: transport)
    }
}

struct NZBGetLink: Decodable {
    let address: String
    let username: String?
    let password: String?

    var parsed: Result<NZBGetConfig, BazarrConfig.Problem> {
        NZBGetConfig.parse(address: address, username: username ?? "", password: password ?? "")
    }
}

struct MDBListLink: Decodable, Hashable {
    let key: String
    let userAgent: String
    /// A file in the app's cache directory.
    let cache: String?
}

/// Whose plex.tv watch history to read: the profile's uuid, and its token.
struct HistoryLink: Decodable {
    let profile: String
    let token: String
}

struct ServiceCheck: Encodable {
    var address: String?
    var version: String?
    var problem: String?

    init(version: String) { self.version = version }
    init(problem: String) { self.problem = problem }

    init(_ parsed: Result<URL, BazarrConfig.Problem>) {
        switch parsed {
        case .success(let url): address = url.absoluteString
        case .failure(let error): problem = String(describing: error)
        }
    }
}

struct MDBListCheck: Encodable {
    var name: String?
    var callsToday: Int?
    var dailyLimit: Int?
    var problem: String?
    var message: String?

    init(_ account: MDBListAccount) {
        name = account.name
        callsToday = account.callsToday
        dailyLimit = account.dailyLimit
    }

    init(problem error: MDBListError) {
        problem = String(describing: error)
        message = error.message
    }
}
