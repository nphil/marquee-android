package com.nphil.marquee.core

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** The least score asked of one source, with the words its chip shows. */
@Immutable
@Serializable
data class RatingChoice(val source: String, val sourceTitle: String, val minimum: Double, val title: String)

/**
 * What Refine and Moods hold on one page: the parts shown as chips, and the [filter] they add up to. The rules are
 * Core's `DiscoverChoice`.
 */
@Immutable
@Serializable
data class DiscoverChoice(
	val kind: SeerrKind = SeerrKind.Movie,
	val mood: Mood? = null,
	val genres: List<DiscoverGenre> = emptyList(),
	/** A genre only the library has; it narrows owned titles only. */
	val libraryGenre: LibraryGenre? = null,
	val years: YearRange? = null,
	val themes: List<DiscoverTheme> = emptyList(),
	val ratings: List<RatingChoice> = emptyList(),
	val language: SeerrNamed? = null,
	val length: NamedChoice? = null,
	val streaming: StreamingChoice? = null,
	val upcoming: Boolean = false,
	val hideWatched: Boolean = false,
	/** Discover leaves watched titles out from the start, so there it is no choice of its own. */
	val hidesWatchedFromStart: Boolean = false,
	val realFilmsOnly: Boolean = true,
) {
	/** A genre as one library names it. */
	@Immutable
	@Serializable
	data class LibraryGenre(val key: String, val title: String)

	/** One removable part of the choice. */
	sealed interface Part {
		data object Mood : Part
		data class Genre(val id: Int) : Part
		data object LibraryGenre : Part
		data object Years : Part
		data class Theme(val id: Int) : Part
		data class Rating(val source: String) : Part
		data object Language : Part
		data object Length : Part
		data object Streaming : Part
		data object Upcoming : Part
		data object HideWatched : Part
	}

	@Immutable
	data class Chip(val part: Part, val title: String)

	/** The search all parts add up to. Genres picked in Refine take the place of the mood's own; themes add up. */
	val filter: DiscoverFilter
		get() {
			val preset = mood?.filter(kind)
			val presetThemes = preset?.themes.orEmpty()
			return DiscoverFilter(
				kind = kind,
				genres = genres.map { it.id }.ifEmpty { preset?.genres.orEmpty() },
				excludedGenres = preset?.excludedGenres.orEmpty(),
				years = years,
				themes = presetThemes + themes.filter { theme -> presetThemes.none { it.id == theme.id } },
				ratings = ratings.map { RatingFloor(it.source, it.minimum) },
				language = language?.code,
				length = length?.id?.takeIf { kind == SeerrKind.Movie },
				streaming = streaming,
				upcoming = upcoming,
				hideWatched = hideWatched,
				realFilmsOnly = realFilmsOnly,
			)
		}

	/** The parts in force, the mood first. */
	val chips: List<Chip>
		get() = buildList {
			mood?.let { add(Chip(Part.Mood, it.name)) }
			genres.forEach { add(Chip(Part.Genre(it.id), it.title)) }
			libraryGenre?.let { add(Chip(Part.LibraryGenre, it.title)) }
			years?.let { add(Chip(Part.Years, it.title())) }
			themes.forEach { add(Chip(Part.Theme(it.id), it.name)) }
			ratings.forEach { add(Chip(Part.Rating(it.source), "${it.sourceTitle} ${it.title}")) }
			language?.let { add(Chip(Part.Language, it.name)) }
			length?.takeIf { kind == SeerrKind.Movie }?.let { add(Chip(Part.Length, it.title)) }
			streaming?.let { add(Chip(Part.Streaming, it.name)) }
			if (upcoming) add(Chip(Part.Upcoming, "Upcoming"))
			if (hideWatched && !hidesWatchedFromStart) add(Chip(Part.HideWatched, "Unwatched"))
		}

	/** Whether anything narrows the list. */
	val isActive: Boolean get() = mood != null || refineIsActive

	/** Whether Refine itself holds a choice. */
	val refineIsActive: Boolean
		get() = genres.isNotEmpty() || libraryGenre != null || years != null || themes.isNotEmpty() || ratings.isNotEmpty() ||
			language != null || length != null || streaming != null || upcoming || (hideWatched && !hidesWatchedFromStart)

	/** Whether Plex answers the choice as the library's own list has always asked: unwatched only, and one of its genres. */
	val isPlain: Boolean get() = copy(libraryGenre = null, hideWatched = hidesWatchedFromStart).isActive.not()

	fun without(part: Part): DiscoverChoice = when (part) {
		Part.Mood -> copy(mood = null)
		is Part.Genre -> copy(genres = genres.filter { it.id != part.id })
		Part.LibraryGenre -> copy(libraryGenre = null)
		Part.Years -> copy(years = null)
		is Part.Theme -> copy(themes = themes.filter { it.id != part.id })
		is Part.Rating -> copy(ratings = ratings.filter { it.source != part.source })
		Part.Language -> copy(language = null)
		Part.Length -> copy(length = null)
		Part.Streaming -> copy(streaming = null)
		Part.Upcoming -> copy(upcoming = false)
		Part.HideWatched -> copy(hideWatched = false)
	}

	/** Drops the mood and every row; the kind and "Real films only" stay. */
	fun cleared() = DiscoverChoice(
		kind, hideWatched = hidesWatchedFromStart, hidesWatchedFromStart = hidesWatchedFromStart, realFilmsOnly = realFilmsOnly,
	)

	/** Drops Refine's rows and keeps the mood. */
	fun clearedRefine() = cleared().copy(mood = mood)

	/** With [genre] added, or taken out when it was there. */
	fun toggling(genre: DiscoverGenre) =
		copy(genres = if (genres.any { it.id == genre.id }) genres.filter { it.id != genre.id } else genres + genre)

	/**
	 * [toggling] on a page that searches libraries, which name genres in their own words ([library]). While the library
	 * is all that is searched ([alone]), a single genre is asked by the library's own name, so its list keeps its
	 * letter rail.
	 */
	fun togglingGenre(
		genre: DiscoverGenre, offered: List<DiscoverGenre>, library: List<LibraryGenre>, alone: Boolean,
	): DiscoverChoice {
		val held = libraryGenre?.let { own -> offered.firstOrNull { it.title.equals(own.title, ignoreCase = true) } }
		val all = copy(genres = genres + listOfNotNull(held), libraryGenre = libraryGenre.takeIf { held == null }).toggling(genre)
		val single = all.genres.singleOrNull()?.takeIf { alone && all.libraryGenre == null } ?: return all
		val own = library.firstOrNull { it.title.equals(single.title, ignoreCase = true) } ?: return all
		return all.copy(genres = emptyList(), libraryGenre = own)
	}

	/** Whether [genre] is picked, under TMDB's name or the library's. */
	fun holds(genre: DiscoverGenre) =
		genres.any { it.id == genre.id } || libraryGenre?.title.equals(genre.title, ignoreCase = true)

	fun toggling(theme: DiscoverTheme) =
		copy(themes = if (themes.any { it.id == theme.id }) themes.filter { it.id != theme.id } else themes + theme)

	/** With the least score of its source set to [rating], or any score again when it was set to just that. */
	fun toggling(rating: RatingChoice): DiscoverChoice {
		val others = ratings.filter { it.source != rating.source }
		return copy(ratings = if (rating in ratings) others else others + rating)
	}

	/** Changes between films and series, keeping what the other kind also has. */
	fun ofKind(kind: SeerrKind, catalogue: DiscoverCatalogue): DiscoverChoice {
		if (kind == this.kind) return this
		val nearest = if (kind == SeerrKind.Tv) NEAREST_SERIES else NEAREST_FILM
		val offered = catalogue.genres(kind).associateBy { it.id }
		val sources = catalogue.ratings(kind).map { it.source }
		return copy(
			kind = kind,
			genres = genres.mapNotNull { offered[it.id] ?: offered[nearest[it.id]] }.distinct(),
			ratings = ratings.filter { it.source in sources },
			length = length.takeIf { kind == SeerrKind.Movie },
			libraryGenre = null,
		)
	}
}

// TMDB gives films and series separate genres that share only some ids.
private val NEAREST_SERIES = mapOf(28 to 10759, 12 to 10759, 14 to 10765, 878 to 10765, 10752 to 10768)
private val NEAREST_FILM = mapOf(10759 to 28, 10765 to 878, 10768 to 10752, 10762 to 10751)
