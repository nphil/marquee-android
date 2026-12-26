package com.nphil.marquee.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the Discover calls (bridge/Sources/MarqueeBridge/DiscoverWire.swift) send and take. Core fixes the moods, the
// themes and Refine's choices, narrows the library and words a request's state; these types carry its answers.

/** One of TMDB's keywords, by the name Core or TMDB gives it. */
@Immutable
@Serializable
data class DiscoverTheme(val id: Int, val name: String, val catalogued: Boolean = false, val related: List<Int> = emptyList())

/** Release years, both ends included; a missing end is open. */
@Immutable
@Serializable
data class YearRange(val from: Int? = null, val to: Int? = null) {
	/** `This year`, `Last 5 years`, `1990s`, `1994`, `1994–1998`, `Since 1994` or `Up to 1959`. */
	fun title(thisYear: Int = java.time.LocalDate.now().year): String = when {
		from == null && to == null -> "Any year"
		from == null -> "Up to $to"
		to == null -> "Since $from"
		from == thisYear && to == thisYear -> "This year"
		from == thisYear - 4 && to == thisYear -> "Last 5 years"
		from == to -> "$from"
		from % 10 == 0 && to == from + 9 -> "${from}s"
		else -> "$from–$to"
	}

	companion object {
		fun decade(first: Int) = YearRange(first, first + 9)
	}
}

/** At least [minimum] on the scale of [source], a `RatingSource` of Core's. */
@Immutable
@Serializable
data class RatingFloor(val source: String, val minimum: Double)

@Immutable
@Serializable
data class StreamingChoice(val provider: Int, val name: String, val region: String)

/** One search as Core takes it. [DiscoverChoice] makes it from what Refine and Moods hold. */
@Immutable
@Serializable
data class DiscoverFilter(
	val kind: SeerrKind,
	/** TMDB genre ids; a title needs one of them. */
	val genres: List<Int> = emptyList(),
	val excludedGenres: List<Int> = emptyList(),
	val years: YearRange? = null,
	val themes: List<DiscoverTheme> = emptyList(),
	val ratings: List<RatingFloor> = emptyList(),
	val language: String? = null,
	val length: String? = null,
	val streaming: StreamingChoice? = null,
	val upcoming: Boolean = false,
	val hideWatched: Boolean = true,
	val realFilmsOnly: Boolean = true,
) {
	/** Whether the library alone cannot follow the choice, so owned titles are found through Seerr's pages too. */
	val libraryNeedsScan: Boolean
		get() = themes.isNotEmpty() || streaming != null || upcoming || ratings.any { it.source != "tmdb" }
}

/** The order of a list from Seerr. The names are Core's `DiscoverSort`. */
@Serializable
enum class DiscoverSort(val wire: String, val title: String) {
	Popular("popular", "Popular"),
	TopRated("topRated", "Top rated"),
	Newest("newest", "Newest"),
	MostVoted("mostVoted", "Most voted"),
}

@Immutable
@Serializable
data class DiscoverGenre(val id: Int, val title: String)

/** A choice Core names and Kotlin sends back by [id]. */
@Immutable
@Serializable
data class NamedChoice(val id: String, val title: String)

/** A preset: one search for films and one for series. */
@Immutable
@Serializable
data class Mood(
	val name: String,
	val movie: DiscoverFilter,
	val tv: DiscoverFilter,
	/** What to say where the library cannot follow all of it; null when it can. */
	val movieNote: String? = null,
	val tvNote: String? = null,
	val narrowsMovies: Boolean = true,
	val narrowsSeries: Boolean = true,
) {
	fun filter(kind: SeerrKind) = if (kind == SeerrKind.Movie) movie else tv
	fun note(kind: SeerrKind) = if (kind == SeerrKind.Movie) movieNote else tvNote

	/** Whether the library can be narrowed by any of it. */
	fun narrows(kind: SeerrKind) = if (kind == SeerrKind.Movie) narrowsMovies else narrowsSeries
}

/** Moods, themes and Refine's choices: fixed by Core and sent without asking anything. */
@Immutable
@Serializable
data class DiscoverCatalogue(
	val moods: List<Family>,
	val themes: List<ThemeFamily>,
	val movieGenres: List<DiscoverGenre>,
	val seriesGenres: List<DiscoverGenre>,
	val lengths: List<NamedChoice>,
	val movieRatings: List<Rating>,
	val seriesRatings: List<Rating>,
	val thisYear: YearRange,
	val lastFiveYears: YearRange,
) {
	@Immutable
	@Serializable
	data class Family(val title: String, val moods: List<Mood>)

	@Immutable
	@Serializable
	data class ThemeFamily(val title: String, val themes: List<DiscoverTheme>)

	/** A score source with the least scores offered for it. */
	@Immutable
	@Serializable
	data class Rating(val source: String, val title: String, val choices: List<Choice>) {
		@Immutable
		@Serializable
		data class Choice(val minimum: Double, val title: String)
	}

	fun genres(kind: SeerrKind) = if (kind == SeerrKind.Movie) movieGenres else seriesGenres
	fun ratings(kind: SeerrKind) = if (kind == SeerrKind.Movie) movieRatings else seriesRatings
}

/** A title's scores; a source that has none is null. [critics], [audience] and [metacritic] are out of 100. */
@Immutable
@Serializable
data class TitleScores(
	@SerialName("tmdbID") val tmdbId: Int = 0,
	val tmdb: Double? = null,
	val imdb: Double? = null,
	val critics: Int? = null,
	val audience: Int? = null,
	val metacritic: Int? = null,
) {
	val isEmpty: Boolean get() = tmdb == null && imdb == null && critics == null && audience == null && metacritic == null
}

/** What a run of Seerr's pages came to: titles in the library and titles to download. */
@Serializable
class DiscoverScan(val library: List<Owned>, val more: List<SeerrTitle>, val totalPages: Int) {
	@Serializable
	class Owned(@SerialName("tmdbID") val tmdbId: Int, val item: PlexItem)
}

/** A title page: Seerr's details with the request rules applied, and what else the page shows. */
@Immutable
@Serializable
data class DiscoverTitle(
	val page: SeerrDetails,
	val scores: TitleScores = TitleScores(),
	val themes: List<DiscoverTheme> = emptyList(),
	val cast: List<Cast> = emptyList(),
	/** A film's directors or a series' creators. */
	val directors: List<String> = emptyList(),
	/** `yyyy-MM-dd`. */
	val releaseDate: String? = null,
) {
	@Immutable
	@Serializable
	data class Cast(@SerialName("tmdbID") val tmdbId: Int, val name: String, val role: String? = null, val photo: String? = null)
}

/** A title whose request is followed. */
@Immutable
@Serializable
data class RequestSubject(val kind: SeerrKind, @SerialName("tmdbID") val tmdbId: Int) {
	/** As [SeerrTitle.id]. */
	val id: String get() = "${kind.wire}/$tmdbId"
}

@Serializable
enum class RequestState {
	@SerialName("notRequested")
	NotRequested,

	@SerialName("awaitingApproval")
	AwaitingApproval,

	@SerialName("declined")
	Declined,

	@SerialName("requested")
	Requested,

	@SerialName("waitingForRelease")
	WaitingForRelease,

	@SerialName("searching")
	Searching,

	@SerialName("downloading")
	Downloading,

	@SerialName("needsAttention")
	NeedsAttention,

	@SerialName("partlyAvailable")
	PartlyAvailable,

	@SerialName("available")
	Available,
}

/** How a request stands. Only what Seerr, Radarr, Sonarr or NZBGet said is set. */
@Immutable
@Serializable
data class RequestReport(
	val kind: SeerrKind,
	@SerialName("tmdbID") val tmdbId: Int,
	val state: RequestState,
	/** Core's words for it: `Getting 62 %`. */
	val title: String,
	/** The release while [RequestState.WaitingForRelease], the last search while [RequestState.Searching]; seconds since 1970. */
	val date: Double? = null,
	/** The app behind a problem, and its words for it. */
	val app: String? = null,
	val reason: String? = null,
	/** Episodes there and episodes out, of a series partly there. */
	val have: Int? = null,
	val total: Int? = null,
	val download: Progress? = null,
	/** The stages from the request to the library, in order. */
	val steps: List<Step> = emptyList(),
	/** The download that needs attention, when another copy can take its place. */
	val problem: Problem? = null,
	/** Radarr or Sonarr is set up and did not answer. */
	val unreachable: String? = null,
) {
	val id: String get() = "${kind.wire}/$tmdbId"

	@Immutable
	@Serializable
	data class Progress(
		/** Core's `DownloadProgress.Phase`: `queued`, `downloading`, `paused`, `finishing`, `importing`. */
		val phase: String,
		val percent: Int? = null,
		val bytesTotal: Long? = null,
		val bytesLeft: Long? = null,
		val secondsLeft: Double? = null,
		val bytesPerSecond: Long? = null,
		/** Of the parts that arrived, how many are whole: a percentage only NZBGet gives. */
		val health: Int? = null,
		/** The release's quality as Radarr or Sonarr names it: `Bluray-1080p`. */
		val quality: String? = null,
	)

	@Immutable
	@Serializable
	data class Step(val kind: Kind, val state: State) {
		@Serializable
		enum class Kind {
			@SerialName("requested") Requested,
			@SerialName("approved") Approved,
			@SerialName("released") Released,
			@SerialName("found") Found,
			@SerialName("downloaded") Downloaded,
			@SerialName("unpacked") Unpacked,
			@SerialName("inLibrary") InLibrary,
		}

		@Serializable
		enum class State {
			@SerialName("done") Done,
			@SerialName("now") Now,
			@SerialName("ahead") Ahead,
			@SerialName("failed") Failed,
		}
	}

	/** [isImport]: the files are here and could not be added, rather than the download having stopped. */
	@Immutable
	@Serializable
	data class Problem(val isImport: Boolean, val quality: String? = null, val bytesTotal: Long? = null)
}

/** What a check of an address or a connection found; [problem] is Core's name for what is wrong. */
@Serializable
data class ServiceCheck(val address: String? = null, val version: String? = null, val problem: String? = null)

@Serializable
data class MdbListAccount(
	val name: String? = null,
	val callsToday: Int? = null,
	val dailyLimit: Int? = null,
	val problem: String? = null,
	val message: String? = null,
)

/** NZBGet's address and login; both are kept sealed. */
@Serializable
internal data class NzbGetLink(val address: String, val username: String = "", val password: String = "") {
	override fun toString() = "NzbGetLink"
}
