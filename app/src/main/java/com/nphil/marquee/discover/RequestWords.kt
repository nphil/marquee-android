package com.nphil.marquee.discover

import androidx.compose.runtime.Immutable
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.SeerrBadge

/** The few words under a poster on its way to the library, and how far it is. */
@Immutable
data class RequestWords(
	val text: String,
	/** Only a real percentage has a bar. */
	val fraction: Float? = null,
	val tone: Tone = Tone.Quiet,
	/** The name of the badge whose mark goes with it. */
	val mark: String,
) {
	enum class Tone { Quiet, Moving, Problem }

	companion object {
		/** What is known of a request: how the apps behind Seerr report it, or Seerr's own [badge] until they have answered. */
		fun of(report: RequestReport?, badge: SeerrBadge?): RequestWords? = report?.let(::of) ?: badge?.let(::of)

		private fun of(badge: SeerrBadge) = when (badge.name) {
			"available" -> RequestWords("Available", mark = badge.name)
			"partiallyAvailable" -> RequestWords("Partly available", mark = badge.name)
			"processing", "approved" -> RequestWords("Requested", mark = "approved")
			"pending" -> RequestWords("Awaiting approval", mark = badge.name)
			"declined" -> RequestWords("Declined", mark = badge.name)
			"failed" -> RequestWords("Needs attention", tone = Tone.Problem, mark = badge.name)
			else -> RequestWords(badge.title, mark = badge.name)
		}

		private fun of(report: RequestReport): RequestWords? = when (report.state) {
			RequestState.NotRequested -> null
			RequestState.AwaitingApproval -> RequestWords("Awaiting approval", mark = "pending")
			RequestState.Declined -> RequestWords("Declined", mark = "declined")
			// Looking for a release is not a state anyone can act on, so it reads as asked for.
			RequestState.Requested, RequestState.Searching -> RequestWords("Requested", mark = "approved")
			RequestState.WaitingForRelease -> RequestWords("Not out yet", mark = "approved")
			RequestState.Downloading -> report.download.let { download ->
				val percent = download?.percent
				when (download?.phase) {
					"queued" -> RequestWords("Queued", tone = Tone.Moving, mark = "processing")
					"finishing", "importing" -> RequestWords("Finishing", 1f, Tone.Moving, "processing")
					"paused" -> RequestWords("Paused", percent?.let { it / 100f }, Tone.Quiet, "processing")
					else -> RequestWords(
						if (percent == null) "Downloading" else "Getting $percent %", percent?.let { it / 100f }, Tone.Moving, "processing",
					)
				}
			}
			RequestState.NeedsAttention -> RequestWords("Needs attention", tone = Tone.Problem, mark = "failed")
			RequestState.PartlyAvailable -> RequestWords(
				if (report.have != null && report.total != null) "${report.have} of ${report.total} episodes" else "Partly available",
				mark = "partiallyAvailable",
			)
			RequestState.Available -> RequestWords("Available", mark = "available")
		}
	}
}
