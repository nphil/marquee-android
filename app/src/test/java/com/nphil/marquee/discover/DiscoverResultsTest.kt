package com.nphil.marquee.discover

import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverFilter
import com.nphil.marquee.core.DiscoverScan
import com.nphil.marquee.core.DiscoverSort
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.Page
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrPage
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.core.YearRange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverResultsTest {
	private val heists = DiscoverTheme(10051, "Heists")
	private val nineties = DiscoverChoice(years = YearRange.decade(1990))

	private fun title(id: Int) = SeerrTitle("movie/$id", SeerrKind.Movie, id, "Title $id")
	private fun owned(id: Int, section: Int = 1) = PlexItem(ratingKey = "$id", librarySectionID = section)

	private open inner class Reads(
		val library: Map<String, List<PlexItem>> = emptyMap(),
		val pages: List<List<SeerrTitle>> = listOf(emptyList()),
		val scan: (DiscoverFilter) -> DiscoverScan = { DiscoverScan(emptyList(), emptyList(), 1) },
	) : DiscoverReads {
		val asked = mutableListOf<String>()

		override suspend fun library(section: String, filter: DiscoverFilter, genre: String?, order: LibraryOrder, start: Int, size: Int): Page<PlexItem> {
			asked += "library $section $start"
			val all = library[section].orEmpty()
			return Page(all.drop(start).take(size), all.size)
		}

		override suspend fun page(filter: DiscoverFilter, sort: DiscoverSort, page: Int) = seerr("page", page)
		override suspend fun more(filter: DiscoverFilter, sort: DiscoverSort, page: Int) = seerr("more", page)
		override suspend fun trending(page: Int, realFilmsOnly: Boolean) = seerr("trending", page)

		private fun seerr(what: String, page: Int): SeerrPage {
			asked += "$what $page"
			return SeerrPage(pages.getOrElse(page - 1) { emptyList() }, page, pages.size)
		}

		override suspend fun scan(filter: DiscoverFilter, sort: DiscoverSort, section: String?, first: Int, last: Int): DiscoverScan {
			asked += "scan $first-$last"
			return scan(filter)
		}
	}

	@Test
	fun ownedTitlesComeFirstLibraryByLibraryThenTheOnesToDownload() = runBlocking {
		val reads = Reads(
			library = mapOf("1" to (1..70).map { owned(it) }, "2" to listOf(owned(100, 2))),
			pages = listOf(listOf(title(1), title(2)), listOf(title(2), title(3))),
		)
		val results = DiscoverResults(reads)
		results.show(DiscoverRequest(nineties, sections = listOf("1", "2")))
		var found = results.state.value
		assertEquals(TitleCount(71), found.ownedCount)
		// The second library waits for the first one's end.
		assertEquals(60, found.owned.size)
		assertEquals(listOf(1, 2, 3), found.more.map { it.tmdbId })
		assertEquals(TitleCount(3), found.moreCount)
		assertEquals(TitleCount(74), found.total(isDiscover = false, seerr = true))

		results.loadMoreOwned()
		found = results.state.value
		assertEquals("100", found.owned.last().ratingKey)
		assertFalse(found.hasMoreOwned)
	}

	@Test
	fun aLongListIsCountedAsAtLeastWhatWasRead() = runBlocking {
		val results = DiscoverResults(Reads(pages = List(9) { page -> (1..20).map { title(page * 20 + it) } }))
		results.show(DiscoverRequest(nineties))
		assertEquals("20+", results.state.value.moreCount.toString())
		results.loadMoreToDownload()
		assertEquals("40+", results.state.value.moreCount.toString())
	}

	@Test
	fun withoutSeerrOrWithAGenreOnlyTheLibraryHasNothingIsAskedOfIt() = runBlocking {
		val reads = Reads(library = mapOf("1" to listOf(owned(1))))
		val results = DiscoverResults(reads)
		results.show(DiscoverRequest(nineties, sections = listOf("1"), seerr = false))
		results.show(DiscoverRequest(DiscoverChoice(libraryGenre = DiscoverChoice.LibraryGenre("9", "Anime")), sections = listOf("1")))
		assertEquals(listOf("library 1 0", "library 1 0"), reads.asked)
		assertEquals(null, results.state.value.moreCount)
	}

	@Test
	fun aThemeReadsBothHalvesFromSeerrsPages() = runBlocking {
		val reads = Reads(scan = { DiscoverScan(listOf(DiscoverScan.Owned(1, owned(1)), DiscoverScan.Owned(2, owned(2, section = 7))), listOf(title(3)), 1) })
		val results = DiscoverResults(reads)
		results.show(DiscoverRequest(DiscoverChoice(themes = listOf(heists)), sections = listOf("1")))
		val found = results.state.value
		// The title of a library that is not searched is left out.
		assertEquals(listOf("1"), found.owned.map { it.ratingKey })
		assertEquals(TitleCount(1), found.ownedCount)
		assertEquals(listOf("scan 1-1"), reads.asked)
	}

	@Test
	fun anAnswerForTheChoiceBeforeIsDropped() = runBlocking {
		val gate = CompletableDeferred<Unit>()
		val reads = object : Reads() {
			override suspend fun page(filter: DiscoverFilter, sort: DiscoverSort, page: Int): SeerrPage {
				if (filter.years != null) gate.await()
				return SeerrPage(listOf(title(if (filter.years != null) 1 else 2)), 1, 1)
			}
		}
		val results = DiscoverResults(reads)
		val slow = launch { results.show(DiscoverRequest(nineties)) }
		yield()
		results.show(DiscoverRequest(DiscoverChoice(upcoming = true)))
		gate.complete(Unit)
		slow.join()
		assertEquals(listOf(2), results.state.value.more.map { it.tmdbId })
	}

	@Test
	fun nothingFoundOffersThePartWhoseRemovalFindsSomething() = runBlocking {
		val reads = Reads(scan = { filter ->
			if (filter.years == null) DiscoverScan(listOf(DiscoverScan.Owned(1, owned(1))), listOf(title(5)), 1) else DiscoverScan(emptyList(), emptyList(), 1)
		})
		val results = DiscoverResults(reads)
		results.show(DiscoverRequest(nineties.copy(themes = listOf(heists)), sections = listOf("1")))
		assertTrue(results.state.value.isEmpty)
		results.readSuggestions()
		assertEquals(listOf("1990s" to 2), results.state.value.suggestions?.map { it.chip.title to it.count.value })
	}

	@Test
	fun aMarkedTitleLeavesTheListAndItsCountAndComesBackWithUndo() = runBlocking {
		val results = DiscoverResults(Reads(pages = listOf(listOf(title(1), title(2)))))
		results.show(DiscoverRequest(nineties))
		results.hide { it.tmdbId == 1 }
		assertEquals(TitleCount(1), results.state.value.moreCount)
		results.hide { false }
		assertEquals(listOf(1, 2), results.state.value.more.map { it.tmdbId })
	}
}
