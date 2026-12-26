package com.nphil.marquee.ui.detail

import androidx.compose.runtime.Immutable
import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.DiscoverTitle
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.seerr.SeerrText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Seerr side of a title's page, for a title in the library as for one that is not: what Seerr knows of it, how its
 * request stands, and sending one. While Seerr is off nothing is asked and [State.on] is false.
 */
internal class TitleDiscovery(private val container: AppContainer, private val scope: CoroutineScope) {
	@Immutable
	data class State(
		val on: Boolean = false,
		val subject: RequestSubject? = null,
		val title: DiscoverTitle? = null,
		/** Which title it is on TMDB is not known, so there is nothing to ask Seerr about. */
		val unknown: Boolean = false,
		/** Why Seerr did not answer, in words; only while nothing it said is shown. */
		val failure: String? = null,
		val report: RequestReport? = null,
		/** A request for it left this page. */
		val sent: Boolean = false,
		val sending: Boolean = false,
		/** Why the last thing asked here was refused, in words. */
		val refusal: String? = null,
	) {
		/** An answer is on its way. */
		val isExpected: Boolean get() = on && title == null && failure == null && !unknown

		val underway: RequestReport? = subject?.let { underway(it, title?.page?.status, report, sent) }

		/** Whether the apps behind Seerr have anything to say about it. */
		val isFollowed: Boolean
			get() = sent || title?.page?.status?.let { it.isOpen || it.badge?.name in Moving } == true

		/** Seerr or Radarr says it is in the library. */
		val isAvailable: Boolean get() = title?.page?.inPlex == true || underway?.state == RequestState.Available
	}

	private val mutable = MutableStateFlow(State())
	val state: StateFlow<State> = mutable.asStateFlow()
	private val attempts = MutableStateFlow(0)

	/** Follows the title [identify] names for as long as the page lives; null when it is not one Seerr can know. */
	fun open(identify: suspend () -> RequestSubject?) {
		scope.launch {
			container.seerr.enabled.collectLatest { on ->
				mutable.value = State(on = on)
				if (!on) return@collectLatest
				val subject = try {
					identify()
				} catch (e: CancellationException) {
					throw e
				} catch (_: Exception) {
					// Plex could not say; the page goes without, as it does where Seerr is off.
					null
				}
				mutable.update { it.copy(subject = subject, unknown = subject == null) }
				if (subject != null) follow(subject)
			}
		}
	}

	private suspend fun follow(subject: RequestSubject) = coroutineScope {
		launch {
			container.requestWatch.reports.map { it[subject.id] }.distinctUntilChanged().collect { report ->
				mutable.update { it.copy(report = report) }
			}
		}
		// A request changes the title's state and what can be asked for next.
		combine(container.seerr.requestsSent, attempts) { sent, attempt -> sent to attempt }.collectLatest {
			try {
				val title = container.discover.title(subject.kind, subject.tmdbId)
				mutable.update { it.copy(title = title, failure = null) }
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				mutable.update { if (it.title == null) it.copy(failure = SeerrText.failure(e)) else it }
			}
		}
	}

	/** Asks Seerr again; what it said before stays on the page. */
	fun reload() {
		mutable.update { it.copy(failure = null) }
		attempts.update { it + 1 }
	}

	/** Downloads the title; of a series the [seasons] given, or every one that can still be asked for. */
	fun request(is4K: Boolean, seasons: Set<Int> = emptySet()) {
		val page = mutable.value.title?.page ?: return
		send { subject ->
			val open = page.seasonChoices(is4K).filter { it.requestable }.mapTo(LinkedHashSet()) { it.number }
			try {
				container.seerr.request(subject.kind, subject.tmdbId, seasons.ifEmpty { open }, is4K)
			} catch (e: Exception) {
				// Someone else asked for it meanwhile: the page shows how that request stands.
				if (!SeerrText.alreadyRequested(e)) throw e
			}
			if (is4K) container.toasts.show("Requested in 4K") else mutable.update { it.copy(sent = true) }
		}
	}

	/** Drops the copy that cannot be finished, for Radarr or Sonarr to find another. */
	fun anotherCopy() = send { subject ->
		try {
			container.discover.anotherCopy(subject)
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			mutable.update { it.copy(refusal = "${if (subject.kind == SeerrKind.Movie) "Radarr" else "Sonarr"} didn’t answer. Try again in a moment.") }
		}
	}

	/** Runs [block] on the app's scope, so leaving the page does not stop it halfway, then asks how the request stands. */
	private fun send(block: suspend (RequestSubject) -> Unit) {
		val subject = mutable.value.subject ?: return
		if (mutable.value.sending) return
		mutable.update { it.copy(sending = true, refusal = null) }
		container.scope.launch {
			try {
				block(subject)
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				mutable.update { it.copy(refusal = SeerrText.failure(e)) }
			}
			container.requestWatch.check(listOf(subject))
			mutable.update { it.copy(sending = false) }
		}
	}

	private companion object {
		/** Seerr's words for a title that is on its way. */
		val Moving = setOf("pending", "processing", "approved")
	}
}
