package com.nphil.marquee.discover

import androidx.compose.runtime.Immutable
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverFilter
import com.nphil.marquee.core.DiscoverScan
import com.nphil.marquee.core.DiscoverSort
import com.nphil.marquee.core.Page
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SectionQuery
import com.nphil.marquee.core.SeerrPage
import com.nphil.marquee.core.SeerrTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How many titles there are, or at least are: a list read in part ends in a plus. */
@Immutable
data class TitleCount(val value: Int, val atLeast: Boolean = false) {
	override fun toString() = "%,d".format(value) + if (atLeast) "+" else ""
}

/** The order of owned titles while Plex narrows them; titles to download follow it as near as TMDB can. */
@Immutable
data class LibraryOrder(val sort: SectionQuery.Sort = SectionQuery.Sort.Title, val reversed: Boolean = false) {
	val discoverSort: DiscoverSort
		get() = when (sort) {
			SectionQuery.Sort.Rating, SectionQuery.Sort.AudienceRating -> DiscoverSort.TopRated
			SectionQuery.Sort.ReleaseDate, SectionQuery.Sort.RecentlyAdded -> DiscoverSort.Newest
			else -> DiscoverSort.Popular
		}
}

/** What finding titles asks of the server and Seerr, so a test can answer without the native core. */
interface DiscoverReads {
	/** Owned titles of one library; [genre] is one the library alone names. */
	suspend fun library(
		section: String, filter: DiscoverFilter, genre: String?, order: LibraryOrder, start: Int, size: Int,
	): Page<PlexItem>

	/** Titles Plex does not have all of. */
	suspend fun page(filter: DiscoverFilter, sort: DiscoverSort, page: Int): SeerrPage

	/** Titles Plex has no part of. */
	suspend fun more(filter: DiscoverFilter, sort: DiscoverSort, page: Int): SeerrPage

	suspend fun trending(page: Int, realFilmsOnly: Boolean): SeerrPage

	/** Both halves of the pages [first] to [last]; [section] keeps the owned titles of one library. */
	suspend fun scan(filter: DiscoverFilter, sort: DiscoverSort, section: String?, first: Int, last: Int): DiscoverScan
}

/** What a page asks for. */
@Immutable
data class DiscoverRequest(
	val choice: DiscoverChoice,
	val sort: DiscoverSort = DiscoverSort.Popular,
	val order: LibraryOrder = LibraryOrder(),
	/** Reads Trending while the choice holds nothing. */
	val trending: Boolean = false,
	/** The libraries to search, in order; null on Discover, which lists only what Plex does not have. */
	val sections: List<String>? = null,
	/** Seerr is on. Without it only the library is searched. */
	val seerr: Boolean = true,
) {
	val isDiscover: Boolean get() = sections == null

	/** Both halves come from Seerr's pages, which order them by [sort]. */
	val scans: Boolean get() = !isDiscover && seerr && choice.filter.libraryNeedsScan
}

/** The titles behind one choice: the owned ones, then the ones to download. */
@Immutable
data class DiscoverFound(
	val owned: List<PlexItem> = emptyList(),
	/** Null until it is known, or while no library is searched. */
	val ownedCount: TitleCount? = null,
	val hasMoreOwned: Boolean = false,
	val more: List<SeerrTitle> = emptyList(),
	/** Null until Seerr has answered, and without Seerr. */
	val moreCount: TitleCount? = null,
	val hasMoreToDownload: Boolean = false,
	/** The first titles of a choice are on their way; the ones before it stay until they arrive. */
	val isLoading: Boolean = true,
	/** The owned titles are in and Seerr has not answered yet. */
	val moreLoading: Boolean = false,
	/** Why the owned titles could not be read. */
	val libraryFailure: Throwable? = null,
	/** Why titles to download, or a later page of them, could not be read; those shown stay. */
	val moreFailure: Throwable? = null,
	/** Set once nothing was found and the counts have been read. */
	val suggestions: List<Suggestion>? = null,
) {
	/** How many titles there would be without one part of the choice. */
	@Immutable
	data class Suggestion(val chip: DiscoverChoice.Chip, val count: TitleCount)

	/** Everything was read and nothing matches. */
	val isEmpty: Boolean
		get() = !isLoading && !moreLoading && owned.isEmpty() && more.isEmpty() && !hasMoreOwned && !hasMoreToDownload &&
			libraryFailure == null && moreFailure == null

	/** Both halves together, for Refine's header; null until both are known. */
	fun total(isDiscover: Boolean, seerr: Boolean): TitleCount? {
		if (isLoading || moreLoading) return null
		val counts = listOfNotNull(ownedCount.takeIf { !isDiscover }, moreCount.takeIf { seerr })
		if (counts.isEmpty()) return null
		return TitleCount(counts.sumOf { it.value }, counts.any { it.atLeast })
	}
}

/**
 * The titles behind one Refine or Moods choice, for one page. The rules are Core's `DiscoverResults` and `DiscoverScan`.
 *
 * - Plex narrows the owned titles where it can; a choice it cannot apply (themes, MDBList's scores) reads both halves
 *   from Seerr's pages instead, a few at a time.
 * - Every [show] starts a new generation, so an answer for the choice before is dropped.
 *
 * Not thread-safe: call it from the main thread.
 */
class DiscoverResults(private val reads: DiscoverReads) {
	private data class SectionList(val key: String, val items: List<PlexItem>, val total: Int) {
		val ended: Boolean get() = items.size >= total
	}

	/** Seerr's list as far as it was read. */
	private data class Pages(
		val titles: List<SeerrTitle> = emptyList(),
		val next: Int = 1,
		/** Null until Seerr has answered once. */
		val total: Int? = null,
		val failure: Throwable? = null,
	) {
		val ended: Boolean get() = total != null && next > total

		fun adding(page: SeerrPage): Pages {
			val seen = titles.mapTo(HashSet()) { it.id }
			// Seerr's pages move while they are read, so a title can come twice.
			return Pages(titles + page.titles.filter { seen.add(it.id) }, page.page + 1, page.totalPages)
		}
	}

	private data class ScanKey(val filter: DiscoverFilter, val sort: DiscoverSort, val section: String?)

	private data class Scanned(
		val owned: List<PlexItem> = emptyList(),
		val more: List<SeerrTitle> = emptyList(),
		val seen: Set<Int> = emptySet(),
		val next: Int = 1,
		val total: Int? = null,
		val failure: Throwable? = null,
	) {
		val ended: Boolean get() = total != null && next > total
		val hasMore: Boolean get() = !ended && next <= SCAN_CAP
	}

	private val mutable = MutableStateFlow(DiscoverFound())
	val state: StateFlow<DiscoverFound> = mutable.asStateFlow()

	private var hidden: (SeerrTitle) -> Boolean = { false }
	private var request: DiscoverRequest? = null
	private var generation = 0
	private var lists: List<SectionList> = emptyList()
	/** Null while the choice shown has no list from Seerr. */
	private var pages: Pages? = null
	/** Null while Plex narrows the owned titles. */
	private var scan: Pair<ScanKey, Scanned>? = null
	private val scans = HashMap<ScanKey, Scanned>()
	private var readingOwned = false
	private var readingMore = false

	/** Leaves titles the profile marked out of the half to download; call again after a mark or Undo. */
	fun hide(hidden: (SeerrTitle) -> Boolean) {
		this.hidden = hidden
		val more = scan?.second?.more ?: pages?.titles ?: return
		mutable.update { it.copy(more = more.filterNot(hidden), moreCount = countMore()) }
	}

	/** Shows a choice. The titles before it stay until the first new ones arrive, so the list behind Refine changes in place. */
	suspend fun show(request: DiscoverRequest) {
		generation += 1
		val current = generation
		this.request = request
		readingOwned = false
		readingMore = false
		mutable.update { it.copy(isLoading = true, moreLoading = false, libraryFailure = null, moreFailure = null, suggestions = null) }
		if (request.scans) showScan(request, current) else showLists(request, current)
	}

	/** Says why the libraries to search are not known; nothing was asked. */
	fun fail(cause: Throwable) {
		generation += 1
		lists = emptyList()
		pages = null
		scan = null
		mutable.value = DiscoverFound(isLoading = false, libraryFailure = cause)
	}

	/** Asks again for the choice shown, after a failure or a change of what the lists hold. */
	suspend fun reload() {
		scans.clear()
		show(request ?: return)
	}

	/** Shows [item] as the server now has it. */
	fun patch(item: PlexItem) {
		fun List<PlexItem>.patched() = if (none { it.ratingKey == item.ratingKey }) this else map { if (it.ratingKey == item.ratingKey) item else it }
		lists = lists.map { it.copy(items = it.items.patched()) }
		scan = scan?.let { (key, found) -> key to found.copy(owned = found.owned.patched()).also { scans[key] = it } }
		mutable.update { it.copy(owned = it.owned.patched()) }
	}

	suspend fun loadMoreOwned() {
		if (scan != null) return loadMoreScan()
		val request = request ?: return
		val index = lists.indexOfFirst { !it.ended }
		if (index < 0 || readingOwned || mutable.value.isLoading) return
		readingOwned = true
		val current = generation
		try {
			val list = lists[index]
			val page = reads.library(
				list.key, request.choice.filter, request.choice.libraryGenre?.title, request.order, list.items.size, LIBRARY_PAGE,
			)
			if (current != generation) return
			val seen = list.items.mapTo(HashSet()) { it.ratingKey }
			val fresh = page.items.filter { seen.add(it.ratingKey) }
			// A list that came back short has changed on the server; it ends here instead of asking for ever.
			val total = if (fresh.isEmpty()) list.items.size else page.total
			lists = lists.toMutableList().also { it[index] = list.copy(items = list.items + fresh, total = total) }
			publishLists()
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			if (current == generation) mutable.update { it.copy(libraryFailure = e) }
		} finally {
			if (current == generation) readingOwned = false
		}
	}

	suspend fun loadMoreToDownload() {
		if (scan != null) return loadMoreScan()
		val request = request ?: return
		val shown = pages ?: return
		if (shown.ended || readingMore || mutable.value.isLoading) return
		readingMore = true
		val current = generation
		try {
			val next = read(request, shown.copy(failure = null)) { it.titles.size > shown.titles.size }
			if (current != generation) return
			pages = next
			publishPages()
		} finally {
			if (current == generation) readingMore = false
		}
	}

	/** Reads how many titles each part of the choice keeps away, for the page that found nothing. */
	suspend fun readSuggestions() {
		val request = request ?: return
		if (!mutable.value.isEmpty || mutable.value.suggestions != null) return
		val current = generation
		val chips = request.choice.chips
		val counts = coroutineScope {
			chips.map { chip ->
				async {
					try {
						count(request.copy(choice = request.choice.without(chip.part)))
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						null
					}
				}
			}.awaitAll()
		}
		if (current != generation) return
		mutable.update { found ->
			found.copy(
				suggestions = chips.zip(counts).mapNotNull { (chip, count) ->
					count?.takeIf { it.value > 0 || it.atLeast }?.let { DiscoverFound.Suggestion(chip, it) }
				},
			)
		}
	}

	// MARK: The library's own lists, and Seerr's beside them

	private suspend fun showLists(request: DiscoverRequest, current: Int) = coroutineScope {
		val downloads = request.seerr && request.choice.libraryGenre == null
		val reading = if (downloads) async { firstTitles(request) } else null
		if (request.sections != null) {
			val found = try {
				Result.success(firstPages(request))
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Result.failure(e)
			}
			if (current != generation) return@coroutineScope
			scan = null
			pages = null
			lists = found.getOrDefault(emptyList())
			val shown = shownOwned()
			mutable.value = DiscoverFound(
				owned = shown,
				ownedCount = if (found.isSuccess) TitleCount(lists.sumOf { it.total }) else null,
				hasMoreOwned = lists.any { !it.ended },
				isLoading = false,
				moreLoading = reading != null,
				libraryFailure = found.exceptionOrNull(),
			)
		}
		val titles = reading?.await()
		if (current != generation) return@coroutineScope
		scan = null
		pages = titles
		if (request.sections == null) lists = emptyList()
		mutable.update { it.copy(isLoading = false, moreLoading = false) }
		publishPages()
	}

	private suspend fun firstPages(request: DiscoverRequest): List<SectionList> = coroutineScope {
		request.sections.orEmpty().map { section ->
			async {
				val page = reads.library(
					section, request.choice.filter, request.choice.libraryGenre?.title, request.order, 0, LIBRARY_PAGE,
				)
				SectionList(section, page.items, if (page.items.isEmpty()) 0 else page.total)
			}
		}.awaitAll()
	}

	/** The first titles; a short list is read to its end at once, so its count is the real one. */
	private suspend fun firstTitles(request: DiscoverRequest): Pages =
		read(request, Pages()) { it.titles.isNotEmpty() && (it.total ?: 0) > EXACT_PAGES }

	/** Reads on until [enough], the list's end, or a run of pages that held nothing to show. */
	private suspend fun read(request: DiscoverRequest, from: Pages, enough: (Pages) -> Boolean): Pages {
		var pages = from
		var asked = 0
		try {
			do {
				val before = pages.titles.size
				pages = pages.adding(titles(request, pages.next))
				asked = if (pages.titles.size > before) 0 else asked + 1
			} while (!pages.ended && !enough(pages) && asked < EMPTY_PAGES)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			return pages.copy(failure = e)
		}
		return pages
	}

	private suspend fun titles(request: DiscoverRequest, page: Int): SeerrPage {
		val filter = request.choice.filter
		return when {
			request.trending && !request.choice.isActive -> reads.trending(page, filter.realFilmsOnly)
			request.isDiscover -> reads.page(filter, request.sort, page)
			else -> reads.more(filter, request.order.discoverSort, page)
		}
	}

	/** One library after the other: the next one's titles show once the one before has ended. */
	private fun shownOwned(): List<PlexItem> {
		if (lists.size == 1) return lists[0].items
		val shown = ArrayList<PlexItem>()
		for (list in lists) {
			shown += list.items
			if (!list.ended) break
		}
		return shown
	}

	private fun publishLists() = mutable.update {
		it.copy(
			owned = shownOwned(), ownedCount = TitleCount(lists.sumOf { list -> list.total }), hasMoreOwned = lists.any { list -> !list.ended },
			libraryFailure = null,
		)
	}

	private fun publishPages() {
		val pages = pages
		mutable.update {
			it.copy(
				more = pages?.titles.orEmpty().filterNot(hidden), moreCount = countMore(),
				hasMoreToDownload = pages != null && pages.total != null && !pages.ended, moreFailure = pages?.failure,
				owned = if (request?.isDiscover == true) emptyList() else it.owned,
				ownedCount = if (request?.isDiscover == true) null else it.ownedCount,
			)
		}
	}

	private fun countMore(): TitleCount? {
		scan?.second?.let { found -> return found.total?.let { TitleCount(found.more.count { !hidden(it) }, !found.ended) } }
		val pages = pages ?: return null
		return pages.total?.let { TitleCount(pages.titles.count { title -> !hidden(title) }, !pages.ended) }
	}

	// MARK: Both halves from Seerr's pages

	private suspend fun showScan(request: DiscoverRequest, current: Int) {
		val key = ScanKey(request.choice.filter, request.sort, request.sections?.singleOrNull())
		val kept = scans[key]
		val found = if (kept?.total != null) kept else readScan(key, Scanned()) { current == generation }
		if (current != generation) return
		scans[key] = found
		scan = key to found
		lists = emptyList()
		pages = null
		mutable.value = DiscoverFound(isLoading = false)
		publishScan()
	}

	private suspend fun loadMoreScan() {
		val (key, shown) = scan ?: return
		if (!shown.hasMore || readingMore || mutable.value.isLoading) return
		readingMore = true
		val current = generation
		try {
			val found = readScan(key, shown.copy(failure = null)) { current == generation }
			scans[key] = found
			if (current != generation) return
			scan = key to found
			publishScan()
		} finally {
			if (current == generation) readingMore = false
		}
	}

	/** Reads on until a few more pages have added titles, or the list ends. */
	private suspend fun readScan(key: ScanKey, from: Scanned, wanted: () -> Boolean): Scanned {
		var found = from
		var read = 0
		var added = false
		while (wanted() && found.hasMore && !(added && read >= PAGES_AT_ONCE)) {
			// The first page alone: it says how many there are, and shows something soonest.
			val last = found.total?.let { minOf(found.next + PAGES_AT_ONCE - 1, it, SCAN_CAP) } ?: found.next
			val pages = try {
				reads.scan(key.filter, key.sort, key.section, found.next, last)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				return found.copy(failure = e)
			}
			val seen = found.seen
			val more = pages.more.filter { it.tmdbId !in seen }.distinctBy { it.id }
			val owned = pages.library.filter { it.tmdbId !in seen }.map { it.item }
			read += last - found.next + 1
			added = added || more.isNotEmpty() || owned.any(::isAsked)
			found = Scanned(
				(found.owned + owned).distinctBy { it.ratingKey }, found.more + more,
				seen + pages.more.map { it.tmdbId } + pages.library.map { it.tmdbId }, last + 1, pages.totalPages,
			)
		}
		return found
	}

	/** Whether an owned title is in a library searched and has the library's own genre. */
	private fun isAsked(item: PlexItem): Boolean {
		val request = request ?: return true
		val section = item.librarySectionID?.toString()
		if (section != null && request.sections?.contains(section) == false) return false
		return request.choice.libraryGenre?.let { it.title in item.genres } ?: true
	}

	private fun publishScan() {
		val found = scan?.second ?: return
		// A genre only the library has says nothing about a title that is not in it.
		val owned = found.owned.filter(::isAsked)
		mutable.update {
			it.copy(
				owned = owned, ownedCount = found.total?.let { TitleCount(owned.size, !found.ended) }, hasMoreOwned = found.hasMore,
				more = found.more.filterNot(hidden), moreCount = countMore(), hasMoreToDownload = found.hasMore,
				moreFailure = found.failure,
			)
		}
	}

	private suspend fun count(request: DiscoverRequest): TitleCount {
		val filter = request.choice.filter
		var total = 0
		if (request.scans) {
			val key = ScanKey(filter, DiscoverSort.Popular, request.sections?.singleOrNull())
			val found = scans[key] ?: reads.scan(filter, key.sort, key.section, 1, 1).let { first ->
				val last = minOf(first.totalPages, EXACT_PAGES)
				val rest = if (last > 1) reads.scan(filter, key.sort, key.section, 2, last) else null
				val owned = (first.library + rest?.library.orEmpty()).distinctBy { it.tmdbId }
				val more = (first.more + rest?.more.orEmpty()).distinctBy { it.id }
				return TitleCount(owned.count { isAsked(it.item) } + more.count { !hidden(it) }, first.totalPages > last)
			}
			return TitleCount(found.owned.count(::isAsked) + found.more.count { !hidden(it) }, !found.ended)
		}
		for (section in request.sections.orEmpty()) {
			total += reads.library(section, filter, request.choice.libraryGenre?.title, LibraryOrder(), 0, 1).total
		}
		if (!request.seerr || request.choice.libraryGenre != null) return TitleCount(total)
		var pages = Pages()
		do pages = pages.adding(titles(request, pages.next)) while (!pages.ended && pages.next <= EXACT_PAGES)
		return TitleCount(total + pages.titles.count { !hidden(it) }, !pages.ended)
	}

	companion object {
		const val LIBRARY_PAGE = 60

		/** Lists of up to this many Seerr pages are read whole for an exact count. */
		const val EXACT_PAGES = 3

		/** Seerr pages scanned at once. */
		const val PAGES_AT_ONCE = 3

		/** The most pages one choice is scanned through: 1,000 titles. Counts keep their plus past it. */
		const val SCAN_CAP = 50

		/** How many pages in a row may hold nothing to show before a list stops asking. */
		const val EMPTY_PAGES = 10
	}
}
