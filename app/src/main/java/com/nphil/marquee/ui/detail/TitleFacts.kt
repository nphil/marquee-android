package com.nphil.marquee.ui.detail

import androidx.compose.runtime.Immutable
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.DiscoverTitle
import com.nphil.marquee.core.ItemText
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PersonSubject
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.TitleScores
import com.nphil.marquee.core.TmdbImages
import com.nphil.marquee.core.backdropPath
import com.nphil.marquee.core.logoPath
import com.nphil.marquee.core.metaLine
import com.nphil.marquee.core.posterPath

/** A title's art: a path on the server or on TMDB. */
@Immutable
internal data class TitleArt(val path: String, val tmdb: Boolean)

@Immutable
internal data class Performer(
	val name: String,
	val role: String?,
	val photo: TitleArt?,
	/** Whose page a tap opens; null for one nothing more is known of. */
	val person: PersonSubject?,
)

/** What the page says about the title itself, from the server's [PlexItem] and Seerr's [DiscoverTitle], whichever are there. */
@Immutable
internal data class TitleFacts(
	val name: String,
	/** The server's path to the title's own lettering. */
	val logo: String? = null,
	val meta: String? = null,
	val scores: TitleScores = TitleScores(),
	/** The server's plain score, out of ten, shown where no source is known. */
	val star: Double? = null,
	val tagline: String? = null,
	val overview: String = "",
	val cast: List<Performer> = emptyList(),
	val themes: List<DiscoverTheme> = emptyList(),
	val about: List<Pair<String, String>> = emptyList(),
) {
	companion object {
		private const val CAST = 30

		fun of(item: PlexItem?, title: DiscoverTitle?, onServer: Boolean): TitleFacts? {
			if (item == null) return title?.let(::online)
			val page = item.type == MediaType.Movie || item.type == MediaType.Show
			val genres = item.genres.ifEmpty { title?.page?.genres.orEmpty() }
			val seerrCast = title?.cast.orEmpty()
			return TitleFacts(
				name = item.title,
				logo = item.logoPath,
				meta = listOfNotNull(item.metaLine, genres.takeIf { page }?.brief()).joinToString(" · ").ifEmpty { null },
				scores = (title?.scores ?: TitleScores()).filledFrom(item.scores),
				star = item.audienceRating ?: item.rating,
				tagline = item.tagline?.ifBlank { null } ?: title?.page?.tagline?.ifBlank { null },
				overview = item.summary.ifBlank { title?.page?.title?.overview.orEmpty() },
				// A title the server lacks has a cast Plex names without saying who they are; Seerr knows them.
				cast = if (!onServer && seerrCast.isNotEmpty()) {
					seerrCast.take(CAST).map(::performer)
				} else {
					item.roles.take(CAST).map { role ->
						Performer(role.name, role.character, role.thumb?.let { TitleArt(it, tmdb = false) }, if (onServer) PersonSubject.of(role, item) else null)
					}
				},
				themes = title?.themes.orEmpty(),
				about = if (page) {
					about(
						item.type == MediaType.Movie, item.directors.ifEmpty { title?.directors.orEmpty() },
						item.originallyAvailableAt ?: title?.releaseDate, item.studio, genres,
					)
				} else {
					emptyList()
				},
			)
		}

		private fun online(title: DiscoverTitle): TitleFacts {
			val page = title.page
			val movie = page.title.kind == SeerrKind.Movie
			val seasons = page.seasons.count { it.number != 0 }.takeIf { it > 0 && !movie }
			return TitleFacts(
				name = page.title.name,
				meta = listOfNotNull(
					page.title.year?.toString(),
					page.runtime?.takeIf { it > 0 && movie }?.let(ItemText::duration),
					seasons?.let { if (it == 1) "1 season" else "$it seasons" },
					page.genres.brief(),
				).joinToString(" · ").ifEmpty { null },
				scores = title.scores,
				tagline = page.tagline?.ifBlank { null },
				overview = page.title.overview,
				cast = title.cast.take(CAST).map(::performer),
				themes = title.themes,
				about = about(movie, title.directors, title.releaseDate, null, page.genres),
			)
		}

		private fun performer(cast: DiscoverTitle.Cast) = Performer(
			cast.name, cast.role, cast.photo?.let { TitleArt(it, tmdb = true) },
			PersonSubject(cast.name, TmdbImages.url(cast.photo, PORTRAIT_PX), tmdbId = cast.tmdbId, character = cast.role),
		)

		private fun about(movie: Boolean, makers: List<String>, released: String?, studio: String?, genres: List<String>) = listOfNotNull(
			makers.takeIf { it.isNotEmpty() }?.let {
				val one = if (movie) "Director" else "Creator"
				(if (it.size == 1) one else "${one}s") to it.joinToString(", ")
			},
			ItemText.airDate(released)?.let { "Released" to it },
			studio?.ifBlank { null }?.let { "Studio" to it },
			genres.takeIf { it.isNotEmpty() }?.let { "Genres" to it.joinToString(", ") },
		)

		private fun List<String>.brief(): String? = take(2).joinToString(", ").ifEmpty { null }

		/** The picture the person's page opens on, which TMDB's image server has ready in this width. */
		private const val PORTRAIT_PX = 342
	}
}

/** The art behind the title. */
internal fun PlexItem.heroArt(): TitleArt? = (backdropPath ?: posterPath)?.let { TitleArt(it, tmdb = false) }

private fun TitleScores.filledFrom(other: TitleScores?): TitleScores = if (other == null) this else copy(
	tmdb = tmdb ?: other.tmdb,
	imdb = imdb ?: other.imdb,
	critics = critics ?: other.critics,
	audience = audience ?: other.audience,
	metacritic = metacritic ?: other.metacritic,
)
