package com.nphil.marquee.playback

import com.nphil.marquee.core.Marker
import com.nphil.marquee.core.PlexItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OffersTest {
	private val next = PlexItem(ratingKey = "9", title = "Next")
	private val intro = listOf(Marker(start = 30_000, end = 90_000))
	private val credits = Marker(start = 2_400_000, end = 2_500_000, isFinal = true)

	@Test
	fun skipIntroShowsInsideTheIntroUntilASecondBeforeItsEnd() {
		assertNull(offerAt(29.9, intro, credits, false, false, next))
		assertEquals(Offer.SkipIntro(90.0), offerAt(30.0, intro, credits, false, false, next))
		assertEquals(Offer.SkipIntro(90.0), offerAt(88.9, intro, credits, false, false, next))
		assertNull(offerAt(89.0, intro, credits, false, false, next))
	}

	@Test
	fun anIntroThatWasSkippedDoesNotComeBack() {
		assertNull(offerAt(40.0, intro, credits, true, false, next))
	}

	@Test
	fun upNextShowsFromTheEndingCreditsWhenAnEpisodeFollows() {
		assertNull(offerAt(2_399.0, intro, credits, false, false, next))
		assertEquals(Offer.UpNext(next), offerAt(2_400.0, intro, credits, false, false, next))
		assertNull("a movie has no episode to go on to", offerAt(2_450.0, intro, credits, false, false, null))
		assertNull("Watch Credits keeps it away", offerAt(2_450.0, intro, credits, false, true, next))

		assertNull("a finale with no credits it ends on plays out", offerAt(2_450.0, intro, null, false, false, next))
	}
}
