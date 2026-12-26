package com.nphil.marquee.ui.requests

import com.nphil.marquee.core.SeerrBadge
import com.nphil.marquee.core.SeerrDetails
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrRequest
import com.nphil.marquee.core.SeerrSeason
import com.nphil.marquee.core.SeerrTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestsRulesTest {
	private val movie = SeerrTitle("movie/1", SeerrKind.Movie, 1, "Wing It!", year = 2024)
	private val series = SeerrTitle("tv/2", SeerrKind.Tv, 2, "Sintel")
	private val blocked = SeerrBadge("pending", "Pending")

	private fun seasons(vararg requestable: Boolean) =
		requestable.mapIndexed { i, ok -> SeerrSeason(i + 1, "Season ${i + 1}", 8, badge = if (ok) null else blocked) }

	@Test
	fun fourKStartsOnlyWhenItIsTheOneThingThatCanBeAsked() {
		assertTrue(RequestsRules.starts4K(SeerrDetails(movie, canRequest4K = true)))
		assertFalse(RequestsRules.starts4K(SeerrDetails(movie, canRequest = true, canRequest4K = true)))
		assertFalse(RequestsRules.starts4K(SeerrDetails(movie, canRequest = true)))
	}

	@Test
	fun aSeriesStartsWithEveryRequestableSeasonOfTheQuality() {
		val details = SeerrDetails(series, seasonChoices = seasons(true, false, true), seasonChoices4K = seasons(false, true))
		assertEquals(setOf(1, 3), RequestsRules.startingSeasons(details, is4K = false))
		assertEquals(setOf(2), RequestsRules.startingSeasons(details, is4K = true))
	}

	@Test
	fun sendNeedsAQualityAndForPartialSeriesASeason() {
		val tv = SeerrDetails(series, canRequest = true, seasonChoices = seasons(true))
		assertFalse(RequestsRules.canSend(tv, is4K = false, chosen = emptySet()))
		assertTrue(RequestsRules.canSend(tv, is4K = false, chosen = setOf(1)))
		assertFalse(RequestsRules.canSend(tv, is4K = true, chosen = setOf(1)))
		assertTrue(RequestsRules.canSend(tv.copy(partialRequests = false), is4K = false, chosen = emptySet()))
		assertTrue(RequestsRules.canSend(SeerrDetails(movie, canRequest = true), is4K = false, chosen = emptySet()))
	}

	@Test
	fun aRequestLineNamesSeasonsAndQuality() {
		fun request(seasons: List<Int>, is4K: Boolean = false) = SeerrRequest(1, SeerrKind.Tv, seasons = seasons, is4K = is4K)
		assertEquals("Season 2", RequestsRules.requestLine(request(listOf(2))))
		assertEquals("Seasons 1, 3 · 4K", RequestsRules.requestLine(request(listOf(3, 1), is4K = true)))
		assertEquals("4K", RequestsRules.requestLine(SeerrRequest(1, SeerrKind.Movie, is4K = true)))
		assertNull(RequestsRules.requestLine(SeerrRequest(1, SeerrKind.Movie)))
	}

	@Test
	fun theMetaLineLeavesOutWhatSeerrDidNotGive() {
		val full = SeerrDetails(movie, genres = listOf("Comedy", "Drama"), runtime = 98)
		assertEquals("2024 · 98 min · Comedy, Drama", RequestsRules.metaLine(full))
		assertEquals("", RequestsRules.metaLine(SeerrDetails(series, runtime = 0)))
	}
}
