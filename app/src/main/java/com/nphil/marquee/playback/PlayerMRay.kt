package com.nphil.marquee.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.nphil.marquee.core.CoreException
import com.nphil.marquee.core.MRayEvent
import com.nphil.marquee.core.MRayLayoutRequest
import com.nphil.marquee.core.MRayPhase
import com.nphil.marquee.core.MRayPlacement
import com.nphil.marquee.core.MRayState
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.mrayNext
import com.nphil.marquee.core.mrayPlace
import com.nphil.marquee.core.mrayRead
import com.nphil.marquee.core.mrayReport
import com.nphil.marquee.core.mrayWords
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * M-Ray over one player: tells Core what the player does and holds what Core answers for the pause screen. While
 * M-Ray is off it does neither. [moment] reads the player from Compose state, so each change in it is one report.
 */
internal class PlayerMRay(
	private val scope: CoroutineScope,
	private val core: MarqueeCore,
	private val on: StateFlow<Boolean>,
	private val moment: () -> Moment,
	private val positionMs: () -> Long,
) {
	/** Where the player stands, as M-Ray sees it. */
	internal sealed interface Moment {
		/** Nothing M-Ray looks at: no title, one from this device or on a receiver, or no picture on this screen. */
		data object Away : Moment

		data class Playing(val session: String) : Moment

		/** Paused, and the picture is on its way to another place. */
		data object Moving : Moment

		/** Standing on one frame; [seeks] tells two stops at the same place apart. */
		data class Paused(val session: String, val seeks: Int) : Moment
	}

	/** What the pause screen shows. */
	var state by mutableStateOf(MRayState())
		private set

	/** Core's words for the search for faces. */
	var finding by mutableStateOf("")
		private set

	/**
	 * M-Ray has the paused screen, in place of the usual controls. It keeps it while the bar is moved to another frame,
	 * whose answer is a second away, and gives it up when there is nothing to show.
	 */
	var up by mutableStateOf(false)
		private set

	/** It has something to show behind the usual controls, whose button brings it back. */
	val waits get() = !up && state.phase != MRayPhase.Hidden

	/** The person asked for the usual controls; M-Ray stays behind them until its button or the next pause. */
	private var dismissed = false
	private var settling = false
	private var settled: Job? = null
	/** The facts already reported as read: a card that comes round again is not reported twice. */
	private val read = mutableSetOf<Int>()

	init {
		scope.launch {
			on.collectLatest { on ->
				if (!on) {
					clear()
					return@collectLatest
				}
				coroutineScope {
					launch { listen() }
					snapshotFlow(moment).collect(::follow)
				}
			}
		}
	}

	/** Brings the usual controls back, until [comeBack] or the next pause. */
	fun dismiss() {
		dismissed = true
		up = false
	}

	fun comeBack() {
		if (!waits) return
		dismissed = false
		up = true
	}

	suspend fun place(revision: Int, request: MRayLayoutRequest): MRayPlacement? = attempt("place") { core.mrayPlace(revision, request) }

	/** The fact numbered [id] was in view long enough to read. */
	fun read(id: Int) {
		if (on.value && read.add(id)) scope.launch { attempt("read") { core.mrayRead(id) } }
	}

	/** The player closed. The last report outlives the player's own scope. */
	fun closed(app: CoroutineScope) {
		if (on.value) app.launch { report(MRayEvent.Closed) }
	}

	private suspend fun follow(moment: Moment) {
		when (moment) {
			Moment.Away -> {
				begin()
				report(MRayEvent.Closed)
			}
			is Moment.Playing -> {
				begin()
				report(MRayEvent.Playing, moment.session)
			}
			Moment.Moving -> {
				settle()
				report(MRayEvent.Seeking)
			}
			is Moment.Paused -> {
				settle()
				// A short seek can be over before it was seen: Core is told of each new frame as one.
				report(MRayEvent.Seeking)
				report(MRayEvent.Paused, moment.session, positionMs())
				settled = scope.launch {
					delay(SETTLE_MS)
					settling = false
					if (state.phase == MRayPhase.Hidden) up = false
				}
			}
		}
	}

	private suspend fun listen() {
		if (finding.isEmpty()) attempt("words") { core.mrayWords() }?.let { finding = it.finding }
		var seen = -1
		while (true) {
			val next = attempt("state") { core.mrayNext(seen) }
			if (next == null) {
				delay(RETRY_MS)
				continue
			}
			seen = next.revision
			if (moment() !is Moment.Paused) continue
			state = next
			if (next.phase != MRayPhase.Hidden) {
				settling = false
				up = !dismissed
			} else if (!settling) {
				up = false
			}
		}
	}

	private fun begin() {
		dismissed = false
		clear()
	}

	private fun settle() {
		settled?.cancel()
		settling = true
		state = MRayState()
	}

	private fun clear() {
		settled?.cancel()
		settling = false
		up = false
		state = MRayState()
	}

	private suspend fun report(event: MRayEvent, session: String? = null, positionMs: Long = 0) {
		attempt("report") { core.mrayReport(event, session, positionMs) }
	}

	/** Only extra to the picture, so a call that fails is noted and nothing else. */
	private suspend fun <T : Any> attempt(name: String, call: suspend () -> T?): T? = try {
		call()
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		Diag.warning(DiagCategory.Player, "mray.$name.failed", "error" to ((e as? CoreException)?.kind?.name ?: e.javaClass.simpleName))
		null
	}

	private companion object {
		/** Past Core's own second before it shows anything. */
		const val SETTLE_MS = 2_000L
		const val RETRY_MS = 5_000L
	}
}
