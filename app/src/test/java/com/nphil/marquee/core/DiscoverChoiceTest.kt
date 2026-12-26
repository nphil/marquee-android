package com.nphil.marquee.core

import com.nphil.marquee.core.DiscoverChoice.LibraryGenre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverChoiceTest {
	private val comedy = DiscoverGenre(35, "Comedy")
	private val crime = DiscoverGenre(80, "Crime")
	private val offered = listOf(comedy, crime)
	private val library = listOf(LibraryGenre("4", "Comedy"), LibraryGenre("9", "Anime"))
	private val heists = DiscoverTheme(10051, "Heists")
	private val cosy = Mood(
		"Cosy",
		movie = DiscoverFilter(SeerrKind.Movie, genres = listOf(35, 10751), excludedGenres = listOf(27), themes = listOf(heists)),
		tv = DiscoverFilter(SeerrKind.Tv, genres = listOf(35)),
	)

	private fun DiscoverChoice.pick(genre: DiscoverGenre, alone: Boolean) = togglingGenre(genre, offered, library, alone)

	@Test
	fun aGenreAloneInALibraryIsAskedByItsOwnNameAndASecondOneMovesBothToTmdbs() {
		val one = DiscoverChoice().pick(comedy, alone = true)
		assertEquals(LibraryGenre("4", "Comedy"), one.libraryGenre)
		assertTrue(one.isPlain && one.holds(comedy))

		val two = one.pick(crime, alone = true)
		assertEquals(null, two.libraryGenre)
		assertEquals(setOf(35, 80), two.filter.genres.toSet())
		assertEquals(one, two.pick(crime, alone = true))
		assertFalse(one.pick(comedy, alone = true).isActive)
	}

	@Test
	fun aGenreIsTmdbsWhereTitlesToDownloadAreListedToo() {
		val picked = DiscoverChoice().pick(comedy, alone = false)
		assertEquals(listOf(comedy), picked.genres)
		// One the library names and TMDB does not stays beside it.
		val anime = DiscoverChoice(libraryGenre = library[1]).pick(comedy, alone = true)
		assertEquals(library[1], anime.libraryGenre)
		assertEquals(listOf(comedy), anime.genres)
	}

	@Test
	fun genresPickedReplaceAMoodsOwnAndThemesAddToThem() {
		val twists = DiscoverTheme(1, "Twists")
		val filter = DiscoverChoice(mood = cosy, genres = listOf(crime), themes = listOf(heists, twists)).filter
		assertEquals(listOf(80), filter.genres)
		assertEquals(listOf(27), filter.excludedGenres)
		assertEquals(listOf(heists, twists), filter.themes)
		assertEquals(listOf(35, 10751), DiscoverChoice(mood = cosy).filter.genres)
	}

	@Test
	fun everyChipRemovesItsPartAndClearAllTheRest() {
		val choice = DiscoverChoice(
			mood = cosy, genres = listOf(comedy), libraryGenre = library[1], years = YearRange.decade(1990), themes = listOf(heists),
			ratings = listOf(RatingChoice("imdb", "IMDb", 7.0, "7+")), language = SeerrNamed("fr", "French"),
			length = NamedChoice("short", "Under 90 min"), streaming = StreamingChoice(8, "Netflix", "GB"), upcoming = true, hideWatched = true,
		)
		assertEquals(
			listOf("Cosy", "Comedy", "Anime", "1990s", "Heists", "IMDb 7+", "French", "Under 90 min", "Netflix", "Upcoming", "Unwatched"),
			choice.chips.map { it.title },
		)
		assertEquals(choice.cleared(), choice.chips.fold(choice) { left, chip -> left.without(chip.part) })
		assertFalse(choice.cleared().isActive)
		assertEquals(cosy, choice.clearedRefine().mood)
	}

	@Test
	fun discoverHidesWatchedTitlesWithoutAChipAndClearAllKeepsItSo() {
		val base = DiscoverChoice(hideWatched = true, hidesWatchedFromStart = true)
		assertFalse(base.isActive)
		assertTrue(base.copy(years = YearRange(2000, null)).cleared().hideWatched)
	}

	@Test
	fun theOtherKindKeepsItsNearestGenresAndDropsWhatItDoesNotHave() {
		val rating = { source: String -> DiscoverCatalogue.Rating(source, source, emptyList()) }
		val catalogue = DiscoverCatalogue(
			emptyList(), emptyList(), offered, listOf(comedy, DiscoverGenre(10759, "Action & Adventure")), emptyList(),
			listOf(rating("imdb"), rating("critics")), listOf(rating("imdb")), YearRange(), YearRange(),
		)
		val films = DiscoverChoice(
			genres = listOf(DiscoverGenre(28, "Action"), DiscoverGenre(12, "Adventure"), crime), libraryGenre = library[1],
			ratings = listOf(RatingChoice("imdb", "IMDb", 7.0, "7+"), RatingChoice("critics", "Critics", 80.0, "80 %")),
			length = NamedChoice("short", "Under 90 min"),
		)
		val series = films.ofKind(SeerrKind.Tv, catalogue)
		assertEquals(listOf(10759), series.genres.map { it.id })
		assertEquals(listOf("imdb"), series.ratings.map { it.source })
		assertEquals(null, series.length)
		assertEquals(null, series.libraryGenre)
	}
}
