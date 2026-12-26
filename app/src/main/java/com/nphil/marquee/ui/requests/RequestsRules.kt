package com.nphil.marquee.ui.requests

import com.nphil.marquee.core.SeerrDetails
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrRequest
import java.text.DateFormat
import java.util.Date

/** The rules of the request sheet, as functions so they can be checked without a screen. */
internal object RequestsRules {
	/** The request sheet starts on 4K only when 4K is the one thing that can be asked. */
	fun starts4K(details: SeerrDetails): Boolean = details.canRequest4K && !details.canRequest

	/** A series starts with every season that can still be requested chosen. */
	fun startingSeasons(details: SeerrDetails, is4K: Boolean): Set<Int> =
		details.seasonChoices(is4K).filter { it.requestable }.mapTo(LinkedHashSet()) { it.number }

	/** Send needs a quality that can be requested, and for a series with partial requests, a season chosen. */
	fun canSend(details: SeerrDetails, is4K: Boolean, chosen: Set<Int>): Boolean =
		details.canRequest(is4K) &&
			(details.title.kind == SeerrKind.Movie || !details.partialRequests || chosen.isNotEmpty())

	/** A request's "Seasons 1, 2 · 4K" line; a movie has only the 4K part. */
	fun requestLine(request: SeerrRequest): String? {
		val seasons = request.seasons.sorted().takeIf { it.isNotEmpty() }?.let { (if (it.size == 1) "Season " else "Seasons ") + it.joinToString(", ") }
		return listOfNotNull(seasons, "4K".takeIf { request.is4K }).joinToString(" · ").ifEmpty { null }
	}

	/** A request's date in the device's short format, or null when Seerr gave none. */
	fun requestDate(request: SeerrRequest, format: DateFormat): String? =
		request.createdAt?.let { format.format(Date((it * 1000).toLong())) }

	/** The title page's "year · N min · genres" line, leaving out what Seerr did not give. */
	fun metaLine(details: SeerrDetails): String = listOfNotNull(
		details.title.year?.toString(),
		details.runtime?.takeIf { it > 0 }?.let { "$it min" },
		details.genres.takeIf { it.isNotEmpty() }?.joinToString(", "),
	).joinToString(" · ")
}
