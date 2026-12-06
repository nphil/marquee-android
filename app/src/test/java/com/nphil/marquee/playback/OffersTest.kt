package com.nphil.marquee.playback

import com.nphil.marquee.core.Marker
import com.nphil.marquee.core.PlexItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OffersTest {
	private val next = PlexItem(ratingKey = "9", title = "Next")
	private val intro = listOf(Marker(start = 30_000, end = 90_000))
	private val ending = Marker(start = 2_400_000, end = 2_500_000, isFinal = true)
	private val credits = listOf(ending)

	private fun at(
		s: Double,
		credits: List<Marker> = this.credits,
		ending: Marker? = this.ending,
		upcoming: PlexItem? = next,
		dismissed: Set<Int> = emptySet(),
		intro: List<Marker> = this.intro,
		introSkipped: Boolean = false,
		seen: Marker? = null,
	) = offerAt(s, intro, credits, ending, introSkipped, dismissed, upcoming, seen)

	@Test
	fun skipIntroShowsInsideTheIntroUntilASecondBeforeItsEnd() {
		assertNull(at(29.9))
		assertEquals(Offer.SkipIntro(90.0), at(30.0))
		assertEquals(Offer.SkipIntro(90.0), at(88.9))
		assertNull(at(89.0))
		assertNull("a skipped intro does not come back", at(40.0, introSkipped = true))
	}

	@Test
	fun upNextShowsOnlyOverTheEndingCreditsThatCoreNamed() {
		assertNull(at(2_399.0))
		assertEquals(Offer.UpNext(next, ending), at(2_400.0))
		assertEquals(Offer.SkipCredits(ending, true), at(2_450.0, upcoming = null))
		assertNull("Watch Credits keeps it away", at(2_450.0, dismissed = setOf(ending.start)))
		assertNull("a finale with no ending credits plays out", at(2_450.0, ending = null, credits = emptyList()))
	}

	@Test
	fun aNonEndingCreditsOffersASkipWithoutAnEpisodeAndAManualNextWithOne() {
		val early = Marker(100_000, 120_000)
		val segments = listOf(early, ending)
		assertEquals(Offer.SkipCredits(early, false), at(100.0, credits = segments, upcoming = null))
		val card = at(110.0, credits = segments) as Offer.UpNext
		assertEquals(false, card.canCountDown)
		assertNull(at(120.0, credits = segments))
		assertEquals(Offer.UpNext(next, ending), at(2_400.0, credits = segments, dismissed = setOf(early.start)))
		assertEquals(true, (at(2_400.0, credits = segments, seen = early) as Offer.UpNext).canCountDown)
	}

	@Test
	fun theEndingCreditsCountEvenWhenTheListLacksThem() {
		assertEquals(Offer.UpNext(next, ending), at(2_400.0, credits = emptyList()))
	}

	@Test
	fun onlyASeenNonEndingMarkerCarriesManualNextDuringTheGag() {
		val seen = Marker(100_000, 120_000)
		fun gag(s: Double, dismissed: Set<Int> = emptySet()) =
			at(s, credits = listOf(seen, ending), seen = seen, dismissed = dismissed) as? Offer.UpNext
		assertEquals(Offer.UpNext(next, seen, ending = false, carried = true), gag(120.0))
		assertEquals(false, gag(500.0)?.canCountDown)
		assertNull(at(99.0, credits = listOf(seen, ending), seen = seen))
		assertNull(gag(121.0, setOf(seen.start)))
		assertEquals(Offer.UpNext(next, ending), gag(2_400.0))
	}

	@Test
	fun aChapterEndingOffersTheCardButNeverCountsDown() {
		val chapter = Marker(100_000, 120_000, fromChapter = true)
		assertEquals(false, (at(110.0, credits = listOf(chapter), ending = chapter) as Offer.UpNext).canCountDown)
		assertEquals(true, (at(2_400.0) as Offer.UpNext).canCountDown)
	}
}
