package com.nphil.marquee.playback

import androidx.media3.common.PlaybackException
import kotlin.math.abs

/**
 * Why a title closes. A stream, a window or the app's presentation going away is never one, and every other path keeps
 * or resumes playback ([TitleMachine]; the contract is `core/docs/PLAYBACK-STATES.md`, summarised in `docs/PLAYBACK.md`).
 */
enum class CloseReason(val label: String) {
	/** Close, Stop or a replacement the person asked for. */
	User("user"),

	/** The current item ended where the title ends. */
	TitleEnd("titleEnd"),

	/** The host went away under the title: the screen was destroyed or the session was cleared, not the person's choice. */
	SessionEnded("sessionEnded"),
}

/** What a recovery attempt answers; [label] is the `reason=` of the `player heal` line. */
enum class HealReason(val label: String) {
	/** The engine reported the end of the item far from the title's end. */
	PrematureEnd("premature-end"),

	/** A read or connection failed on the link or on the server's side. */
	Link("link"),

	/** A new session could not reach the server. */
	Unreachable("unreachable"),

	/** The server no longer has the conversion this session made. */
	SessionLost("session-lost"),

	/** The device's audio output or decoder failed while the title played. */
	ItemFailed("item-failed"),

	/** The engine went idle with no error and nothing here asked it to. */
	EngineStopped("engine-stopped"),
}

/** How a failure is healed: [replan] asks the server for a new session instead of preparing the same stream again. */
data class HealPlan(val reason: HealReason, val replan: Boolean)

/**
 * What heals the engine's error [errorCode], or null when nothing does and the failure takes its way (a conversion by the
 * server for a file the device cannot play, else Retry and Close). With [canFallBack] a decoder failure is left to the
 * server's conversion, which is quicker than trying the same decoder again.
 */
fun healPlan(errorCode: Int, status: Int?, hls: Boolean, canFallBack: Boolean): HealPlan? = when {
	hls && StreamReconnect.sessionLost(status) -> HealPlan(HealReason.SessionLost, replan = true)
	StreamReconnect.isRetryable(errorCode, status) -> HealPlan(HealReason.Link, replan = false)
	errorCode in OUTPUT_ERRORS -> HealPlan(HealReason.ItemFailed, replan = false)
	errorCode in DECODER_ERRORS && !canFallBack -> HealPlan(HealReason.ItemFailed, replan = false)
	else -> null
}

private val OUTPUT_ERRORS = setOf(
	PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
	PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
	PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
	PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED,
)

private val DECODER_ERRORS = setOf(
	PlaybackException.ERROR_CODE_DECODING_FAILED,
	PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
)

/** Where the app's presentation is. Changing it moves the picture and never touches the title. */
enum class Presentation { FullScreen, Mini, PictureInPicture, Background, Locked, ExternalDisplay }

/** What happens to a title. Each event of an item carries the item it belongs to; those of an older one are ignored. */
sealed interface PlaybackEvent {
	/** Another title begins: nothing of the last one's checkpoint, recovery budget or end carries over. */
	data class NewTitle(val item: Int) : PlaybackEvent

	/** The stream is replaced (route, quality, audio, far seek, recovery). Position, intent and queue stay; older items' events are stale. */
	data class Replaced(val item: Int) : PlaybackEvent

	/** The stream is installed: its title length (0 until known) and where it starts, on the title's clock. */
	data class Opened(val item: Int, val durationMs: Long, val startMs: Long) : PlaybackEvent

	/** The playhead is at [clockMs]; [steady] is playing and not waiting for data. */
	data class Ticked(val item: Int, val clockMs: Long, val steady: Boolean) : PlaybackEvent

	/** A seek to [titleMs] on the title's clock was asked for. */
	data class SeekRequested(val titleMs: Long) : PlaybackEvent

	/** The engine is ready, or a seek landed, at [clockMs]. */
	data class Landed(val item: Int, val clockMs: Long) : PlaybackEvent

	/** Play or pause was set. [byUser] is a transport control, the lock screen included; else an interruption (audio focus, headphones out). */
	data class PlayChanged(val wanted: Boolean, val byUser: Boolean) : PlaybackEvent

	/** The engine, or the receiver, reports the item over at [clockMs]. */
	data class Ended(val item: Int, val clockMs: Long, val streamMs: Long = 0, val canReplan: Boolean = false) : PlaybackEvent

	/** The item failed in a way [plan] heals, with the playhead at [clockMs]. */
	data class Failed(val item: Int, val plan: HealPlan, val clockMs: Long) : PlaybackEvent

	/** The engine went idle without an error and nothing here stopped it. */
	data class Stopped(val item: Int, val clockMs: Long) : PlaybackEvent

	/** The wait of recovery attempt [attempt] is over. */
	data class HealDue(val item: Int, val attempt: Int) : PlaybackEvent

	/** Try Again was pressed. */
	data object RetryPressed : PlaybackEvent

	/** The presentation changed. Never closes anything. */
	data class PresentationChanged(val to: Presentation) : PlaybackEvent

	/** The one way a title closes. */
	data class CloseRequested(val reason: CloseReason) : PlaybackEvent
}

/** What the player does about an event. */
sealed interface PlaybackAction {
	/** Log `player heal reason=… at=…` and send [PlaybackEvent.HealDue] after [afterMs]. */
	data class Heal(
		val reason: HealReason, val attempt: Int, val afterMs: Long, val atMs: Long, val item: Int, val replan: Boolean,
	) : PlaybackAction

	/** Start again at [atMs] on the title's clock, playing only if [play]. */
	data class Resume(val atMs: Long, val play: Boolean, val replan: Boolean, val item: Int) : PlaybackAction

	/** The budget is spent: keep the player and the checkpoint, and show Retry and Close. */
	data class GiveUp(val reason: HealReason, val atMs: Long) : PlaybackAction

	/** The title ended: finish or go on to the next episode, once. */
	data class Finish(val clockMs: Long) : PlaybackAction

	/** Cancel a recovery wait. */
	data object CancelHeal : PlaybackAction

	/** Release the session, once. */
	data class Release(val reason: CloseReason) : PlaybackAction
}

/**
 * Who may end a title and what brings one back: the pure decisions of the player (state and events in, actions out), run
 * on the main thread with the caller's monotonic clock. A title ends only by [CloseReason]; a premature end, a failed
 * item or an engine that stopped by itself resumes at the checkpoint after 1, 2, 4 and 8 s ([StreamReconnect]), then
 * leaves Retry and Close. A pause, a newer seek and a close each beat a recovery in progress.
 */
class TitleMachine(private val budget: StreamReconnect = StreamReconnect()) {
	private class Waiting(val item: Int, val attempt: Int, val plan: HealPlan)

	/** How the title closed; null while it is open. Events after a close do nothing. */
	var closed: CloseReason? = null
		private set

	/** Play or pause as the person last set it; an interruption sets it to pause too. */
	var wantsPlay = true
		private set

	/** The item whose events count. */
	var item = 0
		private set

	/** The end was confirmed and handed over; it is not handed over twice. */
	var ended = false
		private set

	/** The budget is spent: Retry and Close show. */
	var waitingForRetry = false
		private set

	private var waiting: Waiting? = null
	private var landing = false
	private var confirmedMs: Long? = null
	private var seekMs: Long? = null
	private var seekAt = 0L
	private var durationMs = 0L
	private var prematureEndMs: Long? = null
	private var repeats = 0

	/** A recovery waits or its stream has not landed yet: nothing is reported to the server meanwhile. */
	val recovering: Boolean get() = waiting != null || landing

	/** The pending seek target, else the last confirmed time; null before the title has played at all. */
	val checkpointMs: Long? get() = seekMs ?: confirmedMs

	/** Recovery attempts since the last settled playback. */
	val attempts: Int get() = budget.attempts

	fun handle(event: PlaybackEvent, nowMs: Long): List<PlaybackAction> {
		if (closed != null) return NONE
		return when (event) {
			is PlaybackEvent.NewTitle -> {
				val cancel = waiting != null
				budget.reset()
				waiting = null
				landing = false
				confirmedMs = null
				seekMs = null
				durationMs = 0
				prematureEndMs = null
				repeats = 0
				ended = false
				waitingForRetry = false
				wantsPlay = true
				item = event.item
				if (cancel) listOf(PlaybackAction.CancelHeal) else NONE
			}
			is PlaybackEvent.Replaced -> {
				val cancel = waiting != null
				waiting = null
				ended = false
				item = event.item
				if (cancel) listOf(PlaybackAction.CancelHeal) else NONE
			}
			is PlaybackEvent.Opened -> {
				if (stale(event.item)) return NONE
				durationMs = event.durationMs
				confirmedMs = event.startMs
				NONE
			}
			is PlaybackEvent.Ticked -> {
				if (stale(event.item)) return NONE
				land(event.clockMs, nowMs)
				if (event.steady && seekMs == null) {
					confirmedMs = event.clockMs
					if (!landing) budget.playing(event.clockMs)
				}
				NONE
			}
			is PlaybackEvent.SeekRequested -> {
				seekMs = event.titleMs
				seekAt = nowMs
				ended = false
				NONE
			}
			is PlaybackEvent.Landed -> {
				if (stale(event.item)) return NONE
				if (landing) {
					landing = false
					budget.landed(event.clockMs)
				}
				land(event.clockMs, nowMs)
				if (seekMs == null) confirmedMs = event.clockMs
				NONE
			}
			is PlaybackEvent.PlayChanged -> {
				wantsPlay = event.wanted
				NONE
			}
			is PlaybackEvent.Ended -> {
				if (stale(event.item) || ended || waiting != null) return NONE
				if (isTitleEnd(event, nowMs)) {
					ended = true
					return listOf(PlaybackAction.Finish(event.clockMs))
				}
				val again = prematureEndMs?.let { abs(it - event.clockMs) <= REPEAT_SLACK_MS } == true
				repeats = if (again) repeats + 1 else 1
				prematureEndMs = event.clockMs
				// The second try asks for a new session: an end that survives that is the stream's own.
				fail(HealPlan(HealReason.PrematureEnd, replan = repeats > 1 && event.canReplan), event.clockMs, nowMs)
			}
			is PlaybackEvent.Failed -> {
				if (stale(event.item)) return NONE
				fail(event.plan, event.clockMs, nowMs)
			}
			is PlaybackEvent.Stopped -> {
				if (stale(event.item) || ended) return NONE
				fail(HealPlan(HealReason.EngineStopped, replan = false), event.clockMs, nowMs)
			}
			is PlaybackEvent.HealDue -> {
				val due = waiting ?: return NONE
				if (due.item != event.item || due.attempt != event.attempt) return NONE
				waiting = null
				landing = true
				listOf(PlaybackAction.Resume(checkpointMs ?: 0L, wantsPlay, due.plan.replan, due.item))
			}
			PlaybackEvent.RetryPressed -> {
				budget.reset()
				waiting = null
				landing = false
				waitingForRetry = false
				wantsPlay = true
				NONE
			}
			is PlaybackEvent.PresentationChanged -> NONE
			is PlaybackEvent.CloseRequested -> {
				closed = event.reason
				waiting = null
				landing = false
				listOf(PlaybackAction.CancelHeal, PlaybackAction.Release(event.reason))
			}
		}
	}

	private fun stale(of: Int) = of != item

	/** A recovery already waiting is the answer to this failure too: the engine reports one failure in more than one way. */
	private fun fail(plan: HealPlan, clockMs: Long, nowMs: Long): List<PlaybackAction> {
		if (waiting != null) return NONE
		if (seekMs == null) confirmedMs = clockMs
		val at = checkpointMs ?: clockMs
		return when (val step = budget.failed(nowMs)) {
			is StreamReconnect.Step.Reconnect -> {
				waiting = Waiting(item, step.attempt, plan)
				waitingForRetry = false
				landing = false
				listOf(PlaybackAction.Heal(plan.reason, step.attempt, step.afterMs, at, item, plan.replan))
			}
			StreamReconnect.Step.GiveUp -> {
				waitingForRetry = true
				landing = false
				listOf(PlaybackAction.GiveUp(plan.reason, at))
			}
		}
	}

	/** A pending seek is done once the playhead is near it, or when it has waited long enough that it is not coming. */
	private fun land(clockMs: Long, nowMs: Long) {
		val target = seekMs ?: return
		if (abs(clockMs - target) <= LAND_SLACK_MS || nowMs - seekAt > SEEK_EXPIRES_MS) seekMs = null
	}

	/**
	 * The item's end is the title's end: it is the current item, no seek is still to land, and the clock is within
	 * [END_SLACK_MS] of the stream's own length ([PlaybackEvent.Ended.streamMs], when the engine reports a complete one)
	 * and otherwise of the length Plex lists (never more than half a short title). With no length the end itself is the
	 * evidence. Plex's length can run past the stream, so an end that comes back at the very place it was healed from,
	 * twice, the second time from a new session, is the stream's end: a cut that survives fresh streams is not a hiccup.
	 */
	private fun isTitleEnd(event: PlaybackEvent.Ended, nowMs: Long): Boolean {
		land(event.clockMs, nowMs)
		if (seekMs != null) return false
		val length = if (event.streamMs > 0) event.streamMs else durationMs
		if (length <= 0) return true
		if (event.clockMs >= length - minOf(END_SLACK_MS, length / 2)) return true
		return repeats >= 2 && prematureEndMs?.let { abs(it - event.clockMs) <= REPEAT_SLACK_MS } == true
	}

	companion object {
		/** The clock may stop this far short of the length for the item's end to be the title's. */
		const val END_SLACK_MS = 2_000L
		private const val REPEAT_SLACK_MS = 1_000L

		/** A seek has landed once the playhead is this near its target. */
		const val LAND_SLACK_MS = 10_000L
		private const val SEEK_EXPIRES_MS = 30_000L

		private val NONE = emptyList<PlaybackAction>()
	}
}

/** What a confirmed end does. */
enum class EndOutcome { Finish, Advance }

/**
 * What the end of a title that is over leads to: the next episode when one is known and the person did not set Sleep at
 * End, either because its Up Next countdown is running or the profile's autoplay goes on at the end; else the title is
 * finished. The final episode has no successor.
 */
fun endOutcome(hasNext: Boolean, sleepsAtEnd: Boolean, countdownRunning: Boolean, playsNextAtEnd: Boolean): EndOutcome = when {
	!hasNext || sleepsAtEnd -> EndOutcome.Finish
	countdownRunning || playsNextAtEnd -> EndOutcome.Advance
	else -> EndOutcome.Finish
}
