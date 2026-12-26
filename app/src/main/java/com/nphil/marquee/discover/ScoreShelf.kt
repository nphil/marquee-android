package com.nphil.marquee.discover

import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.TitleScores
import com.nphil.marquee.core.wire
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The scores under posters, read a moment after the posters show and only for those on screen. A title's scores are
 * read once a session; Core keeps MDBList's between sessions.
 *
 * Not thread-safe: call it from the main thread.
 */
internal class ScoreShelf(
	private val scope: CoroutineScope,
	/** How many titles one call may name. */
	private val batch: suspend () -> Int,
	private val read: suspend (SeerrKind, List<Int>) -> List<TitleScores>,
) {
	private val shelf = HashMap<String, MutableStateFlow<TitleScores?>>()
	private val wanted = LinkedHashMap<String, Pair<SeerrKind, Int>>()
	private val asked = HashSet<String>()
	private var reading = false

	/** The scores of one title; null until they are in, and empty when no source has any. */
	fun of(kind: SeerrKind, tmdbId: Int): StateFlow<TitleScores?> = flow("${kind.wire}/$tmdbId")

	/** Asks for a title whose poster is on screen. */
	fun want(kind: SeerrKind, tmdbId: Int) {
		val id = "${kind.wire}/$tmdbId"
		if (id in asked) return
		wanted[id] = kind to tmdbId
		if (reading) return
		reading = true
		scope.launch {
			try {
				// The rest of the row arrives within this, so it goes in the same call.
				delay(GATHER)
				while (wanted.isNotEmpty()) next()
			} finally {
				reading = false
			}
		}
	}

	/** The poster left the screen before its scores were asked for. */
	fun drop(kind: SeerrKind, tmdbId: Int) {
		wanted.remove("${kind.wire}/$tmdbId")
	}

	/** Reads every title again when next shown: MDBList was turned on or off. */
	fun forget() {
		asked.clear()
		shelf.values.forEach { it.value = null }
	}

	private suspend fun next() {
		val limit = batch()
		val kind = wanted.values.firstOrNull()?.first ?: return
		val ids = wanted.values.filter { it.first == kind }.map { it.second }.take(limit)
		ids.forEach { id ->
			wanted.remove("${kind.wire}/$id")
			asked += "${kind.wire}/$id"
		}
		try {
			read(kind, ids).forEach { scores -> flow("${kind.wire}/${scores.tmdbId}").value = scores }
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			// Scores are an extra: without them the poster stands as it is, and the next time it shows asks again.
			asked -= ids.map { "${kind.wire}/$it" }.toSet()
			wanted.clear()
			Diag.notice(DiagCategory.Integration, "scores.failed", "error" to e.javaClass.simpleName)
		}
	}

	private fun flow(id: String) = shelf.getOrPut(id) { MutableStateFlow(null) }

	private companion object {
		const val GATHER = 150L
	}
}
