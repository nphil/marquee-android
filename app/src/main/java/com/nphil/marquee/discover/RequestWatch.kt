package com.nphil.marquee.discover

import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.RequestSubject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Where requests stand, asked again while a page shows them: every ten seconds while something downloads, else once a
 * minute. A round that fails leaves the last answers standing.
 */
internal class RequestWatch(private val read: suspend (List<RequestSubject>) -> List<RequestReport>) {
	private val mutable = MutableStateFlow<Map<String, RequestReport>>(emptyMap())

	/** By [RequestReport.id]; every page shows the same report of a title. */
	val reports: StateFlow<Map<String, RequestReport>> = mutable.asStateFlow()

	/** Follows [subjects] until the page showing them cancels it. */
	suspend fun watch(subjects: List<RequestSubject>) {
		if (subjects.isEmpty()) return
		while (true) {
			val downloading = check(subjects).any { it.state == RequestState.Downloading }
			delay(if (downloading) DOWNLOADING else RESTING)
		}
	}

	/** One round now, after a request was sent or a search started. */
	suspend fun check(subjects: List<RequestSubject>): List<RequestReport> = try {
		read(subjects).also { found -> mutable.update { it + found.associateBy(RequestReport::id) } }
	} catch (e: CancellationException) {
		throw e
	} catch (_: Exception) {
		subjects.mapNotNull { mutable.value[it.id] }
	}

	/** Another profile has other requests. */
	fun forget() {
		mutable.value = emptyMap()
	}

	private companion object {
		const val DOWNLOADING = 10_000L
		const val RESTING = 60_000L
	}
}
