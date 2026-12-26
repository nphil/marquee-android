package com.nphil.marquee.ui.requests

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nphil.marquee.core.SeerrCatalogue
import com.nphil.marquee.core.SeerrGenre
import com.nphil.marquee.core.SeerrRequest
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.seerr.Seerr
import com.nphil.marquee.seerr.SeerrText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Discover: the rows of Core's catalogue, each loaded on its own so one failing row does not hide the rest. */
class DiscoverModel(private val seerr: Seerr) : ViewModel() {
	@Immutable
	data class Shelf(
		val row: SeerrCatalogue.Row,
		val titles: List<SeerrTitle> = emptyList(),
		val genres: List<SeerrGenre> = emptyList(),
	) {
		val isEmpty: Boolean get() = titles.isEmpty() && genres.isEmpty()
	}

	@Immutable
	data class State(
		val shelves: List<Shelf> = emptyList(),
		/** A load is on its way; what was shown stays until it arrives. */
		val loading: Boolean = true,
		/** The first failure of the last load, in words; shown only when no row has anything to show. */
		val failure: String? = null,
		val loaded: Boolean = false,
	) {
		val failed: Boolean get() = !loading && failure != null && shelves.all { it.isEmpty }
		val nothing: Boolean get() = !loading && loaded && failure == null && shelves.all { it.isEmpty }
	}

	private val mutableState = MutableStateFlow(State())
	val state: StateFlow<State> = mutableState.asStateFlow()
	private var job: Job? = null
	private var loadedAt = 0L

	init {
		// A request changes badges on every shelf.
		viewModelScope.launch { seerr.requestsSent.drop(1).collect { load(force = true) } }
		viewModelScope.launch { seerr.realFilmsOnly.drop(1).collect { load(force = true) } }
	}

	/** Loads the rows unless they are fresh: the screen asks every time it appears. */
	fun load(force: Boolean = false) {
		val fresh = mutableState.value.loaded && SystemClock.elapsedRealtime() - loadedAt < FRESH_MILLIS
		if (!force && (fresh || job?.isActive == true)) return
		job?.cancel()
		job = viewModelScope.launch {
			mutableState.update { it.copy(loading = true) }
			val rows = seerr.catalogue().rows
			if (mutableState.value.shelves.map { it.row.id } != rows.map { it.id }) {
				mutableState.update { it.copy(shelves = rows.map(::Shelf)) }
			}
			var failure: String? = null
			coroutineScope {
				for (row in rows) {
					launch {
						try {
							val loaded = load(row)
							mutableState.update { state -> state.copy(shelves = state.shelves.map { if (it.row.id == row.id) loaded else it }) }
						} catch (e: CancellationException) {
							throw e
						} catch (e: Exception) {
							if (failure == null) failure = SeerrText.failure(e)
						}
					}
				}
			}
			loadedAt = SystemClock.elapsedRealtime()
			mutableState.update { it.copy(loading = false, loaded = true, failure = failure) }
		}
	}

	private suspend fun load(row: SeerrCatalogue.Row): Shelf = when {
		row.shelf != null -> Shelf(row, titles = seerr.discover(row.shelf))
		row.genres != null -> Shelf(row, genres = seerr.genreCards(row.genres))
		else -> Shelf(row)
	}

	private companion object {
		/** Rows younger than this are not asked for again when the screen reappears. */
		const val FRESH_MILLIS = 300_000L
	}
}

/** My Requests: the account's recent requests, newest first, as Core returns them. */
class MyRequestsModel(private val seerr: Seerr) : ViewModel() {
	@Immutable
	data class State(
		val requests: List<SeerrRequest> = emptyList(),
		val loading: Boolean = true,
		val loaded: Boolean = false,
		val failure: String? = null,
		/** When [requests] arrived, in epoch milliseconds. */
		val loadedAt: Long? = null,
	)

	private val mutableState = MutableStateFlow(State())
	val state: StateFlow<State> = mutableState.asStateFlow()
	private var job: Job? = null

	init {
		viewModelScope.launch { seerr.requestsSent.drop(1).collect { load() } }
	}

	/** Loads the list; one on its way is replaced. What was shown stays until the new list arrives or fails. */
	fun load() {
		job?.cancel()
		job = viewModelScope.launch {
			mutableState.update { it.copy(loading = true, failure = null) }
			try {
				val requests = seerr.requests()
				mutableState.update { it.copy(requests = requests, loading = false, loaded = true, loadedAt = System.currentTimeMillis()) }
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				mutableState.update { it.copy(loading = false, failure = SeerrText.failure(e)) }
			}
		}
	}

	/** Loads once, when the page first appears. */
	fun loadIfNeeded() {
		val state = mutableState.value
		if (!state.loaded && job?.isActive != true) load()
	}
}

/** Search: what is typed, and the titles Seerr finds for it a moment after the last key. */
class SearchModel(private val seerr: Seerr) : ViewModel() {
	@Immutable
	sealed interface State {
		/** Nothing typed, or only spaces. */
		data object Idle : State

		data object Loading : State

		/** [query] is what was asked, trimmed, for the empty message. */
		data class Found(val query: String, val titles: List<SeerrTitle>) : State

		data class Failed(val message: String) : State
	}

	private val mutableText = MutableStateFlow("")
	val text: StateFlow<String> = mutableText.asStateFlow()
	private val mutableState = MutableStateFlow<State>(State.Idle)
	val state: StateFlow<State> = mutableState.asStateFlow()
	private val retries = MutableStateFlow(0)

	init {
		viewModelScope.launch {
			// Typing and a retry both start a search; a newer one replaces one still going.
			combine(mutableText, retries) { text, retry -> text.trim() to retry }
				.collectLatest { (query, retry) ->
					if (query.isEmpty()) {
						mutableState.value = State.Idle
						return@collectLatest
					}
					if (retry == 0) delay(DEBOUNCE_MILLIS)
					search(query)
				}
		}
		// A request changes the badges on the titles shown.
		viewModelScope.launch {
			seerr.requestsSent.drop(1).collect {
				val shown = mutableState.value as? State.Found ?: return@collect
				try {
					mutableState.value = State.Found(shown.query, seerr.search(shown.query))
				} catch (e: CancellationException) {
					throw e
				} catch (e: Exception) {
					// The titles shown stay; their badges are one request behind.
				}
			}
		}
	}

	fun edit(text: String) {
		mutableText.value = text
		retries.value = 0
	}

	fun retry() {
		retries.update { it + 1 }
	}

	private suspend fun search(query: String) {
		mutableState.value = State.Loading
		mutableState.value = try {
			State.Found(query, seerr.search(query))
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			State.Failed(SeerrText.failure(e))
		}
	}

	private companion object {
		const val DEBOUNCE_MILLIS = 300L
	}
}
