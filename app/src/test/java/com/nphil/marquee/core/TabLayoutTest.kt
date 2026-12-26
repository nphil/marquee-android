package com.nphil.marquee.core

import com.nphil.marquee.core.Destination.Discover
import com.nphil.marquee.core.Destination.Home
import com.nphil.marquee.core.Destination.LiveTv
import com.nphil.marquee.core.Destination.Movies
import com.nphil.marquee.core.Destination.MyRequests
import com.nphil.marquee.core.Destination.Saved
import com.nphil.marquee.core.Destination.Shows
import com.nphil.marquee.core.Destination.Watchlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabLayoutTest {
	private val all = Destination.entries.toSet()
	private val withoutSeerr = TabLayout.available(seerrEnabled = false)

	@Test
	fun theSidebarShowsEveryTabAndAPhonesBarTheMainPlaces() {
		assertEquals(listOf(Home, Movies, Shows, Discover, LiveTv, Watchlist, Saved), TabLayout.standard.tabs(all))
		assertEquals(listOf(Home, Movies, Shows, Discover, LiveTv), TabLayout.standard.tabs(all, limit = 5))
		// Discover offers to connect Seerr, so it is there without it.
		assertEquals(listOf(Home, Movies, Shows, Discover, LiveTv), TabLayout.standard.tabs(withoutSeerr, limit = 5))
	}

	@Test
	fun pastItsLimitABarGivesUpSavedAndTheWatchlistBeforeAMainPlace() {
		val layout = TabLayout.standard.reordered(listOf(Home, Saved, Watchlist, Movies, Shows))
		assertEquals(listOf(Home, Watchlist, Movies, Shows, Discover, LiveTv), layout.tabs(all, limit = 6))
		assertEquals(listOf(Home, Movies, Shows), layout.tabs(all, limit = 3))
	}

	@Test
	fun aPhonesBarHoldsOneTabPer72DpFromThreeToFive() {
		assertEquals(5, TabLayout.phoneLimit(599f))
		assertEquals(5, TabLayout.phoneLimit(360f))
		assertEquals(4, TabLayout.phoneLimit(320f))
		assertEquals(3, TabLayout.phoneLimit(150f))
	}

	@Test
	fun homeIsAlwaysATabAndAnUnavailablePlaceIsNot() {
		val layout = TabLayout(order = listOf(MyRequests, Home, Movies), shown = setOf(MyRequests, Movies))
		assertEquals(listOf(Home, Movies), layout.tabs(withoutSeerr))
		assertEquals(listOf(MyRequests, Home, Movies), layout.tabs(all))
	}

	@Test
	fun aSwitchChangesOnlyWithRoomAndNeverForHomeOrAnUnavailablePlace() {
		val roomy = TabLayout(Destination.entries, setOf(Home, Movies, Shows, Discover))
		assertFalse(roomy.canSwitch(Home, all, limit = 5))
		assertFalse(roomy.canSwitch(MyRequests, withoutSeerr, limit = 5))
		val full = roomy.withTab(Watchlist, true, all, limit = 5)
		assertEquals(listOf(Home, Movies, Shows, Discover, Watchlist), full.tabs(all, limit = 5))
		// Five tabs fill a phone's bar: an off one cannot come on, an on one can still go off.
		assertFalse(full.canSwitch(LiveTv, all, limit = 5))
		assertEquals(listOf(Home, Shows, Discover, Watchlist), full.withTab(Movies, false, all, limit = 5).tabs(all, limit = 5))
		// The sidebar has no bar to fill.
		assertTrue(full.canSwitch(LiveTv, all))
	}

	@Test
	fun aSavedLayoutReadsBackAndDropsNamesThisVersionDoesNotKnow() {
		val layout = TabLayout.standard.reordered(listOf(Watchlist, Home, Movies)).withTab(Movies, false, all)
		assertEquals(layout, TabLayout.saved(layout.savedOrder, layout.savedShown))
		val later = TabLayout.saved(listOf("Nope", "Movies"), listOf("Movies", "Nope"))
		assertEquals(Movies, later.order.first())
		assertEquals(setOf(Home, Movies), later.shown)
	}

	@Test
	fun aLayoutFromBeforeMoviesAndTvShowsWerePlacesKeepsItsOrder() {
		val untouched = TabLayout.saved(
			listOf("Home", "Library", "LiveTv", "Watchlist", "Requests", "Downloads", "Search"),
			listOf("Home", "Library", "LiveTv", "Watchlist", "Requests", "Search"),
		)
		assertEquals(listOf(Home, Movies, Shows, LiveTv, Watchlist, Discover, Saved), untouched.tabs(all))
		// Discover was not a tab there: it takes its place after the libraries.
		val edited = TabLayout.saved(listOf("Watchlist", "Home", "Library", "LiveTv"), listOf("Home", "Library", "Search"))
		assertEquals(listOf(Home, Movies, Shows, Discover), edited.tabs(all, limit = 4))
		assertFalse(Watchlist in edited.shown)
	}
}
