package com.nphil.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the Seerr calls (bridge/Sources/MarqueeBridge/SeerrWire.swift) send and take. Core decides the badges, the
// seasons a title can be requested for and whether this account may request it; these types carry its answers.

@Serializable
enum class SeerrKind {
	@SerialName("movie")
	Movie,

	@SerialName("tv")
	Tv,
}

/** A status Core words and Kotlin draws: [name] is the case (`available`, `partiallyAvailable`, ...), [title] its label. */
@Serializable
data class SeerrBadge(val name: String, val title: String)

@Serializable
data class SeerrTitle(
	/** `movie/603`: unique across kinds, the key of a list. */
	val id: String,
	val kind: SeerrKind,
	@SerialName("tmdbID") val tmdbId: Int,
	val name: String,
	val year: Int? = null,
	val posterPath: String? = null,
	val backdropPath: String? = null,
	val overview: String = "",
	val badge: SeerrBadge? = null,
	/** A film the profile watched on some Plex server; only the Discover calls say. */
	val watched: Boolean? = null,
)

@Serializable
data class SeerrPage(val titles: List<SeerrTitle>, val page: Int, val totalPages: Int) {
	val hasMore: Boolean get() = page < totalPages
}

@Serializable
data class SeerrUser(val id: Int, val name: String)

@Serializable
data class SeerrServerSettings(
	val movie4KEnabled: Boolean = false,
	val series4KEnabled: Boolean = false,
	val partialRequestsEnabled: Boolean = true,
	val specialEpisodesEnabled: Boolean = false,
)

@Serializable
data class SeerrGenre(val id: Int, val name: String, val backdropPath: String? = null)

/** A language or a streaming region: Seerr's code and its name. */
@Serializable
data class SeerrNamed(val code: String, val name: String)

@Serializable
data class SeerrProvider(val id: Int, val name: String)

@Serializable
data class SeerrSeason(
	val number: Int,
	val name: String,
	val episodeCount: Int,
	/** Why the season cannot be requested now; null when it can. */
	val badge: SeerrBadge? = null,
) {
	val requestable: Boolean get() = badge == null
}

/** A request on My Requests, with its title when Seerr knows it. */
@Serializable
data class SeerrRequest(
	val id: Int,
	val kind: SeerrKind,
	@SerialName("tmdbID") val tmdbId: Int? = null,
	val is4K: Boolean = false,
	val seasons: List<Int> = emptyList(),
	val requesterName: String? = null,
	/** Seconds since 1970. */
	val createdAt: Double? = null,
	val badge: SeerrBadge? = null,
	val title: SeerrTitle? = null,
)

/**
 * One quality's standing on the title page. While a request is open, [requestedAt] is when it was made, in seconds
 * since 1970, and [requestedBy] who made it when that was another account.
 */
@Serializable
data class SeerrStatus(val badge: SeerrBadge, val requestedBy: String? = null, val requestedAt: Double? = null)

/** The Plex item Seerr links a title to; [confirmed] when the link names the signed-in server. */
@Serializable
data class SeerrPlexLink(val ratingKey: String, val confirmed: Boolean)

/** What [seerrFind] answers: the library's item, or how long until it is worth asking again. */
@Serializable
data class SeerrPlexLookup(val ratingKey: String? = null, val retryAfterMs: Long? = null)

/** A title page, with the account's rules already applied. */
@Serializable
data class SeerrDetails(
	val title: SeerrTitle,
	val tagline: String? = null,
	val genres: List<String> = emptyList(),
	val runtime: Int? = null,
	val seasons: List<SeerrSeason> = emptyList(),
	val status: SeerrStatus? = null,
	val status4K: SeerrStatus? = null,
	val canRequest: Boolean = false,
	val canRequest4K: Boolean = false,
	/** The Request button's words; null when there is nothing to request. */
	val requestLabel: String? = null,
	val seasonChoices: List<SeerrSeason> = emptyList(),
	val seasonChoices4K: List<SeerrSeason> = emptyList(),
	val partialRequests: Boolean = true,
	val watchlistAddRequests: Boolean = false,
	/** Seerr calls the title available, so the Plex library should hold it: [seerrFind] gets the item. */
	val inPlex: Boolean = false,
	val plexLink: SeerrPlexLink? = null,
	/** The videos TMDB lists for the title, trailers and teasers. */
	val trailers: List<TrailerVideo> = emptyList(),
) {
	/** Whether either quality can be requested: the Request button. */
	val canRequestAny: Boolean get() = canRequest || canRequest4K

	fun seasonChoices(is4K: Boolean): List<SeerrSeason> = if (is4K) seasonChoices4K else seasonChoices
	fun canRequest(is4K: Boolean): Boolean = if (is4K) canRequest4K else canRequest
}

/** The Discover rows in order. */
@Serializable
data class SeerrCatalogue(val rows: List<Row>) {
	/** A Discover row: a shelf of titles, or genre cards for one kind. */
	@Serializable
	data class Row(
		val id: String,
		val title: String,
		val shelf: String? = null,
		val genres: SeerrKind? = null,
		/** The choice its heading opens the full list of; null for Trending, which mixes films and series. */
		val filter: DiscoverFilter? = null,
	)
}

/** The answer of `seerr.parse`: [problem] is `scheme`, `host`, `plaintext` or `key`, or null for an address Seerr can be asked at. */
@Serializable
data class SeerrParsed(val problem: String? = null, val address: String? = null)

/** A bridge answer: [session] is a sign-in cookie to keep, present only when a Plex sign-in happened during the call. */
@Serializable
data class SeerrReply<T>(val value: T, val session: String? = null)
