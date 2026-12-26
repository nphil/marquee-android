package com.nphil.marquee.discover

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nphil.marquee.AppContainer
import com.nphil.marquee.browse.SectionBrowser
import com.nphil.marquee.browse.ServerLibrary
import com.nphil.marquee.browse.browsableLibraries
import com.nphil.marquee.browse.librariesOf
import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.DiscoverCatalogue
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverSort
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.LibrarySection
import com.nphil.marquee.core.PlexDirectory
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SectionQuery
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrNamed
import com.nphil.marquee.core.SeerrProvider
import com.nphil.marquee.core.StreamingChoice
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The page a [FinderModel] finds for, which decides what is searched. */
enum class FinderPlace(val kind: SeerrKind? = null) {
	/** A list opened from a title page, such as a theme's: every library of the kind, then what can be downloaded. */
	Everything,

	/** The library the page shows, then what can be downloaded. */
	Movies(SeerrKind.Movie),
	Shows(SeerrKind.Tv),

	/** Only what is not in the library. */
	Discover,
}

/** Languages, countries and streaming services, which only Seerr knows. */
@Immutable
data class RefineOptions(
	val languages: List<SeerrNamed> = emptyList(),
	val regions: List<SeerrNamed> = emptyList(),
	val region: String = "US",
	/** Null while they load. */
	val providers: List<SeerrProvider>? = null,
	val failed: Boolean = false,
)

/** The country whose streaming services are offered: the one picked, the one of the service picked, then the device's. */
internal fun streamingRegion(picked: String?, chosen: String?, device: String, offered: List<SeerrNamed>): String =
	picked ?: chosen ?: device.takeIf { code -> offered.any { it.code == code } } ?: "US"

/**
 * What Refine and Moods hold on one page, and the titles behind it. It outlives the page being left and, through
 * [saved], the process.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FinderModel(
	private val container: AppContainer,
	val place: FinderPlace,
	/** What the page was opened with; "Clear all" returns to it. */
	private val base: DiscoverChoice,
	/** Shows results even while nothing is picked, as a list opened with "See all" does. */
	private val whole: Boolean,
	private val trending: Boolean,
	private val saved: SavedStateHandle,
) : ViewModel() {
	private data class Asked(
		val choice: DiscoverChoice, val sort: DiscoverSort, val order: LibraryOrder, val seerr: Boolean, val library: String?, val attempt: Int,
	)

	private val results = DiscoverResults(container.discover)
	private val source = ServerLibrary(container.browse.source)
	private val mutableChoice = MutableStateFlow(restored() ?: base)
	private val mutableSort = MutableStateFlow(DiscoverSort.Popular)
	private val mutableOrder = MutableStateFlow(LibraryOrder())
	private val mutableGenres = MutableStateFlow<List<PlexDirectory>>(emptyList())
	private val mutableOptions = MutableStateFlow(RefineOptions())
	private val mutableThemes = MutableStateFlow<List<DiscoverTheme>?>(null)
	private val mutablePulling = MutableStateFlow(false)
	private val attempt = MutableStateFlow(0)
	private val library = MutableStateFlow<String?>(null)
	private var browser: SectionBrowser? = null
	private var sections: List<LibrarySection>? = null
	private var pickedRegion: String? = null
	private var providersJob: Job? = null
	private var themesJob: Job? = null
	private var asked = false

	val seerr: StateFlow<Boolean> = container.seerr.enabled

	val choice: StateFlow<DiscoverChoice> = combine(mutableChoice, container.seerr.realFilmsOnly) { choice, real -> choice.copy(realFilmsOnly = real) }
		.stateIn(viewModelScope, SharingStarted.Eagerly, mutableChoice.value.copy(realFilmsOnly = container.seerr.realFilmsOnly.value))

	val sort: StateFlow<DiscoverSort> = mutableSort.asStateFlow()
	val order: StateFlow<LibraryOrder> = mutableOrder.asStateFlow()

	/** The genres of the library shown, in its own words. */
	val libraryGenres: StateFlow<List<PlexDirectory>> = mutableGenres.asStateFlow()

	val catalogue: StateFlow<DiscoverCatalogue?> = combine(container.seerr.enabled, container.mdblist.enabled) { _, _ -> }
		.mapLatest {
			try {
				container.discover.catalogue()
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				null
			}
		}
		.stateIn(viewModelScope, SharingStarted.Eagerly, null)

	val options: StateFlow<RefineOptions> = mutableOptions.asStateFlow()

	/** Themes found by typing; null while they are looked up. */
	val themes: StateFlow<List<DiscoverTheme>?> = mutableThemes.asStateFlow()

	/** Whether a pull-to-refresh is under way. */
	val pulling: StateFlow<Boolean> = mutablePulling.asStateFlow()

	val found: StateFlow<DiscoverFound> = combine(results.state, container.changes.state.map { it.deleted }.distinctUntilChanged()) { found, deleted ->
		found.copy(owned = deleted.removing(found.owned))
	}.stateIn(viewModelScope, SharingStarted.Eagerly, results.state.value)

	init {
		viewModelScope.launch {
			combine(container.feedback.marks, choice.map { it.hideWatched }.distinctUntilChanged()) { marks, hides -> marks to hides }
				.collect { (marks, hides) -> results.hide { marks.hides(it, hides) } }
		}
		viewModelScope.launch {
			combine(choice, combine(mutableSort, mutableOrder, ::Pair), container.seerr.enabled, library, attempt) { choice, (sort, order), seerr, library, attempt ->
				Asked(choice, sort, order, seerr, library, attempt)
			}.distinctUntilChanged().collectLatest(::ask)
		}
		viewModelScope.launch { followChanges() }
	}

	/** The parts picked here, without what the page was opened with. */
	fun chips(choice: DiscoverChoice): List<DiscoverChoice.Chip> {
		val held = if (choice.kind == base.kind) base.chips.toSet() else emptySet()
		return choice.chips.filter { it !in held }
	}

	/** Whether [name], which the page was opened with, still says what it lists. */
	fun keepsName(choice: DiscoverChoice, sort: DiscoverSort): Boolean = choice.kind == base.kind &&
		if (base.chips.isEmpty()) choice.chips.isEmpty() && sort == DiscoverSort.Popular else choice.chips.containsAll(base.chips)

	/** Whether the results take the page's place. */
	fun showsResults(choice: DiscoverChoice): Boolean = when {
		whole -> true
		place.kind != null -> !choice.isPlain
		else -> choice.isActive
	}

	/** Whether the order menu holds Discover's orders instead of the library's; null while the list has only one order. */
	fun sortsDiscover(choice: DiscoverChoice, seerr: Boolean): Boolean? = when {
		place != FinderPlace.Discover -> seerr && choice.filter.libraryNeedsScan
		trending && !choice.isActive -> null
		else -> true
	}

	fun change(edit: (DiscoverChoice) -> DiscoverChoice) {
		mutableChoice.update { edit(it.copy(realFilmsOnly = container.seerr.realFilmsOnly.value)) }
		saved[CHOICE] = CoreJson.encodeToString(DiscoverChoice.serializer(), mutableChoice.value)
	}

	/** Back to what the page was opened with; Movies or TV Shows stays. */
	fun clear() = change { choice -> if (choice.kind == base.kind) base else choice.cleared() }

	fun choose(kind: SeerrKind) {
		val catalogue = catalogue.value ?: return
		change { it.ofKind(kind, catalogue) }
		providersJob?.cancel()
		mutableOptions.update { it.copy(providers = null, failed = false) }
	}

	fun sortBy(sort: DiscoverSort) {
		mutableSort.value = sort
	}

	fun sortBy(sort: SectionQuery.Sort) {
		browser?.sortBy(sort)
		if (browser == null) mutableOrder.value = LibraryOrder(sort)
	}

	fun order(reversed: Boolean) {
		browser?.order(reversed)
		if (browser == null) mutableOrder.update { it.copy(reversed = reversed) }
	}

	fun retry() = attempt.update { it + 1 }

	fun refresh() {
		viewModelScope.launch {
			mutablePulling.value = true
			sections = null
			try {
				results.reload()
			} finally {
				mutablePulling.value = false
			}
		}
	}

	fun loadMoreOwned() {
		viewModelScope.launch { results.loadMoreOwned() }
	}

	fun loadMoreToDownload() {
		viewModelScope.launch { results.loadMoreToDownload() }
	}

	fun patch(item: PlexItem) = results.patch(item)

	/**
	 * Finds in the library [browser] shows, for as long as it is shown. A choice the library's own list can hold
	 * (unwatched, one of its genres) is kept there, so it is remembered per library as it always was.
	 */
	suspend fun browse(browser: SectionBrowser): Unit = coroutineScope {
		val changed = library.value != browser.section.key
		this@FinderModel.browser = browser
		if (changed) {
			val kept = browser.options.value
			mutableGenres.value = emptyList()
			change { choice ->
				if (choice.isPlain) {
					choice.copy(hideWatched = kept.unwatchedOnly, libraryGenre = kept.genre?.let { DiscoverChoice.LibraryGenre(it.key, it.title) })
				} else {
					choice.copy(libraryGenre = null)
				}
			}
			library.value = browser.section.key
		}
		launch { browser.options.collect { mutableOrder.value = LibraryOrder(it.sort, it.reversed) } }
		launch { browser.genres.collect { mutableGenres.value = it } }
		choice.collect { choice ->
			if (!choice.isPlain) return@collect
			browser.filterUnwatched(choice.hideWatched)
			browser.filterGenre(choice.libraryGenre?.let { PlexDirectory(key = it.key, title = it.title) })
		}
	}

	/** Reads the languages once, for Refine's own page of them. */
	suspend fun loadLanguages() {
		if (mutableOptions.value.languages.isNotEmpty()) return
		val languages = answer { container.seerr.languages() } ?: return
		mutableOptions.update { it.copy(languages = languages.sortedBy { language -> language.name.lowercase() }) }
	}

	suspend fun loadStreaming() {
		if (mutableOptions.value.regions.isEmpty()) {
			val regions = answer { container.seerr.watchRegions() }.orEmpty()
			mutableOptions.update { it.copy(regions = regions.sortedBy { region -> region.name.lowercase() }) }
		}
		loadProviders()
	}

	fun chooseRegion(code: String) {
		pickedRegion = code
		// A service picked keeps its name; only the country asked changes.
		change { choice -> choice.copy(streaming = choice.streaming?.let { StreamingChoice(it.provider, it.name, code) }) }
		loadProviders()
	}

	fun loadProviders() {
		val region = streamingRegion(pickedRegion, choice.value.streaming?.region, Locale.getDefault().country, mutableOptions.value.regions)
		providersJob?.cancel()
		mutableOptions.update { it.copy(region = region, providers = null, failed = false) }
		providersJob = viewModelScope.launch {
			val providers = answer { container.seerr.watchProviders(choice.value.kind, region) }
			mutableOptions.update { it.copy(providers = providers, failed = providers == null) }
		}
	}

	/** Looks up themes by name a moment after the typing stops. */
	fun findThemes(text: String) {
		themesJob?.cancel()
		mutableThemes.value = null
		if (text.isBlank()) return
		themesJob = viewModelScope.launch {
			delay(SETTLE)
			mutableThemes.value = answer { container.discover.themes(text.trim()) }.orEmpty()
		}
	}

	private suspend fun ask(now: Asked) {
		if (!showsResults(now.choice) || (place == FinderPlace.Discover && !now.seerr)) return
		// Several choices in a row ask once.
		if (asked) delay(SETTLE)
		asked = true
		val keys = when (place) {
			FinderPlace.Discover -> null
			FinderPlace.Movies, FinderPlace.Shows -> listOf(now.library ?: return)
			FinderPlace.Everything -> try {
				allSections(now.choice.kind)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				return results.fail(e)
			}
		}
		results.show(DiscoverRequest(now.choice, now.sort, now.order, trending, keys, now.seerr))
		results.readSuggestions()
	}

	private suspend fun allSections(kind: SeerrKind): List<String> {
		val all = sections ?: source.sections().also { sections = it }
		val profile = container.browse.source.place.value?.profile
		val hidden = if (profile == null) emptySet() else container.browse.preferences.hiddenLibraries(profile).first()
		return librariesOf(kind, browsableLibraries(all, hidden)).map { it.key }
	}

	/** Owned titles changed elsewhere in the app show as the server now has them. */
	private suspend fun followChanges() {
		var seen = container.changes.state.value.revision
		container.changes.state.collect { now ->
			if (now.revision == seen) return@collect
			val touched = now.keysAfter(seen)
			seen = now.revision
			val stale = results.state.value.owned.map { it.ratingKey }.filter { it in touched }
			if (stale.isNotEmpty()) answer { source.refetch(stale) }?.forEach(results::patch)
		}
	}

	private fun restored(): DiscoverChoice? = saved.get<String>(CHOICE)?.let { text ->
		runCatching { CoreJson.decodeFromString(DiscoverChoice.serializer(), text) }.getOrNull()
	}

	private companion object {
		const val CHOICE = "choice"
		val SETTLE = 250.milliseconds
	}
}

/** What [read] answers, or null when it failed. */
private suspend fun <T> answer(read: suspend () -> T): T? = try {
	read()
} catch (e: CancellationException) {
	throw e
} catch (_: Exception) {
	null
}
