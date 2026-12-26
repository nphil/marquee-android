package com.nphil.marquee.ui.detail

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import com.nphil.marquee.R
import com.nphil.marquee.core.ItemText
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestReport.Step
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrSeason
import com.nphil.marquee.core.SeerrStatus
import kotlin.math.ceil

/** How the device writes the times on a title's page; each takes seconds since 1970. */
internal class TitleClock(
	/** "13:31" today, else "3 Dec". */
	val moment: (Double) -> String,
	/** "Today 13:31". */
	val exact: (Double) -> String,
	/** "30 June 2027". */
	val day: (Double) -> String,
)

/** The words of the main button while a title is on its way. */
internal enum class StatusFace(val words: String, @DrawableRes val icon: Int) {
	Requested("Requested", R.drawable.ic_schedule),
	Downloading("Downloading", R.drawable.ic_download),
	Finishing("Finishing", R.drawable.ic_download),
	Problem("Problem", R.drawable.ic_error),
}

@Immutable
internal data class StepRow(val state: Step.State, val text: String, val fact: String? = null)

@Immutable
internal data class Figure(val value: String, val label: String)

/**
 * Where the title's download stands: what the apps behind Seerr [report], or Seerr's own [status] until they have
 * answered. [sent] says a request left this page, which the others may not know yet. Null when nothing is on its way.
 */
internal fun underway(subject: RequestSubject, status: SeerrStatus?, report: RequestReport?, sent: Boolean): RequestReport? {
	val known = report?.takeUnless { sent && it.state == RequestState.NotRequested }
		?: RequestReport(subject.kind, subject.tmdbId, status.asState(), title = "")
	return when (known.state) {
		RequestState.NotRequested, RequestState.Declined ->
			if (sent) RequestReport(subject.kind, subject.tmdbId, RequestState.Requested, title = "") else null
		// Part of a series being there is no download on its way unless the rest was asked for.
		RequestState.PartlyAvailable -> known.takeIf { sent || status?.isOpen == true }
		else -> known
	}
}

/** Whether a request for it is open. */
internal val SeerrStatus.isOpen: Boolean get() = requestedAt != null || requestedBy != null

private fun SeerrStatus?.asState(): RequestState = when (this?.badge?.name) {
	"available" -> RequestState.Available
	"partiallyAvailable" -> RequestState.PartlyAvailable
	"pending" -> RequestState.AwaitingApproval
	"processing", "approved", "failed" -> RequestState.Requested
	"declined" -> RequestState.Declined
	else -> RequestState.NotRequested
}

/** What a title's page says about its download. */
internal object TitleWords {
	fun face(report: RequestReport): StatusFace = when (report.state) {
		RequestState.Downloading -> when (report.download?.phase) {
			"finishing", "importing" -> StatusFace.Finishing
			else -> StatusFace.Downloading
		}
		RequestState.Available -> StatusFace.Finishing
		RequestState.NeedsAttention -> StatusFace.Problem
		else -> StatusFace.Requested
	}

	/** How far the button is filled: only a real percentage fills it. */
	fun fill(report: RequestReport): Float? = when (report.download?.phase) {
		"downloading", "paused" -> report.download.percent?.let { it / 100f }
		else -> null
	}

	/** One line on how it stands. [searches]: Radarr or Sonarr is set up, so a copy is known to be looked for. */
	fun line(report: RequestReport, searches: Boolean): String {
		report.unreachable?.let { return "$it can’t be reached" }
		return when (report.state) {
			RequestState.AwaitingApproval -> "Waiting for approval in Seerr"
			RequestState.Requested, RequestState.Searching, RequestState.NotRequested, RequestState.Declined ->
				if (searches) "Looking for a copy" else "Seerr has the request"
			RequestState.WaitingForRelease -> "Waiting for a release"
			RequestState.Downloading -> downloading(report.download)
			RequestState.NeedsAttention -> if (report.problem?.isImport == true) "The files could not be added" else "The download stopped"
			RequestState.PartlyAvailable -> episodes(report)?.let { "$it in the library" } ?: "Partly in the library"
			RequestState.Available -> "Waiting for Plex to list it"
		}
	}

	private fun downloading(download: RequestReport.Progress?): String {
		val percent = download?.percent?.let { "$it %" }
		return when (download?.phase) {
			"queued" -> "Waiting its turn"
			"paused" -> if (percent == null) "Paused" else "Paused at $percent"
			"finishing" -> "Repairing and unpacking"
			"importing" -> "Adding to the library"
			else -> listOfNotNull(percent, minutesLeft(download)?.let { "about ${ItemText.left(it)}" }).joinToString(" · ").ifEmpty { "Downloading" }
		}
	}

	private fun minutesLeft(download: RequestReport.Progress?): Int? =
		download?.secondsLeft?.takeIf { it > 0 }?.let { ceil(it / 60).toInt() }

	private fun episodes(report: RequestReport): String? =
		if (report.have != null && report.total != null) "${report.have} of ${report.total} episodes" else null

	fun steps(report: RequestReport, status: SeerrStatus?, clock: TitleClock): List<StepRow> {
		val requested = StepRow(Step.State.Done, status?.requestedBy?.let { "Requested by $it" } ?: "Requested", status?.requestedAt?.let(clock.moment))
		// Until the apps have answered the request itself is all that is known.
		if (report.steps.isEmpty()) return listOf(requested)
		return report.steps.map { step ->
			val done = step.state == Step.State.Done
			val now = step.state == Step.State.Now
			when (step.kind) {
				Step.Kind.Requested -> requested.copy(state = step.state)
				Step.Kind.Approved -> StepRow(step.state, if (now) "Waiting for approval" else "Approved")
				Step.Kind.Released -> StepRow(
					step.state, "Release", report.date?.takeIf { report.state == RequestState.WaitingForRelease }?.let(clock.day),
				)
				Step.Kind.Found -> StepRow(step.state, if (now) "Looking for a copy" else "Found", if (done) copy(report) else null)
				Step.Kind.Downloaded -> StepRow(
					step.state, if (done) "Downloaded" else "Downloading", report.download?.percent?.takeIf { now }?.let { "$it %" },
				)
				Step.Kind.Unpacked -> StepRow(step.state, "Repair and unpack")
				Step.Kind.InLibrary -> StepRow(
					step.state, if (step.state == Step.State.Failed) "Adding to the library" else "In the library",
					episodes(report)?.takeIf { report.state == RequestState.PartlyAvailable },
				)
			}
		}
	}

	/** "1080p · 8.6 GB", of the copy that was found. */
	private fun copy(report: RequestReport): String? = listOfNotNull(
		(report.download?.quality ?: report.problem?.quality)?.substringAfterLast('-'),
		(report.download?.bytesTotal ?: report.problem?.bytesTotal)?.let(ItemText::fileSize),
	).joinToString(" · ").ifEmpty { null }

	fun figures(report: RequestReport, clock: TitleClock): List<Figure> {
		if (report.state == RequestState.Searching || report.state == RequestState.Requested) {
			return listOfNotNull(report.date?.let { Figure(clock.exact(it), "Last search") })
		}
		val download = report.download?.takeIf { it.phase == "downloading" || it.phase == "paused" } ?: return emptyList()
		return listOfNotNull(
			minutesLeft(download)?.takeIf { download.phase == "downloading" }?.let { Figure(ItemText.duration(it), "Time left") },
			download.bytesLeft?.let { Figure(ItemText.fileSize(it), "Left") },
			download.bytesPerSecond?.let { Figure("${ItemText.fileSize(it)}/s", "Speed") },
			download.health?.let { Figure("$it %", "Health") },
		)
	}

	/** Where the figures come from. */
	fun source(report: RequestReport): String = when {
		report.download?.bytesPerSecond != null -> "Live from NZBGet"
		report.kind == SeerrKind.Movie -> "From Radarr"
		else -> "From Sonarr"
	}

	/** What the seasons [picked] come to, none meaning every one that can still be asked for: "Season 1 · 8 episodes". */
	fun seasons(choices: List<SeerrSeason>, picked: Set<Int>): String {
		val open = choices.filter { it.requestable }
		val chosen = if (picked.isEmpty()) open else open.filter { it.number in picked }
		val numbers = chosen.filter { it.number != 0 }.map { it.number }
		val names = when {
			picked.isEmpty() && open.size == choices.size -> if (open.size == 1) open.first().label else "All seasons"
			picked.isEmpty() -> if (open.size == 1) "The missing season" else "All ${open.size} missing seasons"
			numbers.isEmpty() -> "Specials"
			else -> (if (numbers.size == 1) "Season " else "Seasons ") + numbers.joinToString(", ") + if (numbers.size < chosen.size) " and specials" else ""
		}
		val episodes = chosen.sumOf { it.episodeCount ?: 0 }
		return if (episodes == 0) names else "$names · $episodes ${if (episodes == 1) "episode" else "episodes"}"
	}

	private val SeerrSeason.label: String get() = if (number == 0) "Specials" else "Season $number"

	/** The seasons picked after a tap on [number]; every one of [open] picked is the same as none, which means all. */
	fun toggled(picked: Set<Int>, number: Int, open: Set<Int>): Set<Int> {
		val next = if (number in picked) picked - number else picked + number
		return if (next == open) emptySet() else next
	}
}
