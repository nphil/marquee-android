package com.nphil.marquee.discover

import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.SeerrBadge
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrNamed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RequestWordsTest {
	private fun words(state: RequestState, download: RequestReport.Progress? = null, have: Int? = null, total: Int? = null) =
		RequestWords.of(RequestReport(SeerrKind.Movie, 603, state, "", have = have, total = total, download = download), null)

	@Test
	fun onlyARealPercentageIsSaidAndHasABar() {
		val known = words(RequestState.Downloading, RequestReport.Progress("downloading", percent = 62))
		assertEquals("Getting 62 %" to 0.62f, known?.let { it.text to it.fraction })
		val unknown = words(RequestState.Downloading, RequestReport.Progress("downloading"))
		assertEquals("Downloading", unknown?.text)
		assertNull(unknown?.fraction)
		assertNull(words(RequestState.Downloading, RequestReport.Progress("queued", percent = 0))?.fraction)
	}

	@Test
	fun theAppsBehindSeerrAreBelievedBeforeItsBadge() {
		val report = RequestReport(SeerrKind.Movie, 603, RequestState.NeedsAttention, "")
		assertEquals("Needs attention", RequestWords.of(report, SeerrBadge("approved", "Approved"))?.text)
		assertEquals("Requested", RequestWords.of(null, SeerrBadge("processing", "Processing"))?.text)
		assertEquals("3 of 8 episodes", words(RequestState.PartlyAvailable, have = 3, total = 8)?.text)
		assertNull(words(RequestState.NotRequested))
	}

	@Test
	fun theStreamingCountryIsTheOnePickedThenTheServicesThenTheDevices() {
		val offered = listOf(SeerrNamed("GB", "United Kingdom"), SeerrNamed("US", "United States"))
		assertEquals("DE", streamingRegion("DE", "FR", "GB", offered))
		assertEquals("FR", streamingRegion(null, "FR", "GB", offered))
		assertEquals("GB", streamingRegion(null, null, "GB", offered))
		assertEquals("US", streamingRegion(null, null, "JP", offered))
	}
}
