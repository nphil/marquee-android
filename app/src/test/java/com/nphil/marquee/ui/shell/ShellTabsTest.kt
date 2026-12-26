package com.nphil.marquee.ui.shell

import com.nphil.marquee.core.Destination
import com.nphil.marquee.core.TabLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class ShellTabsTest {
	private val withSeerr = TabLayout.available(true)
	private val withoutSeerr = TabLayout.available(false)

	@Test
	fun aSelectedTabThatLeftTheBarFallsBackToHome() {
		val tabs = listOf(Destination.Home, Destination.Movies, Destination.Discover)
		assertEquals("Movies", selectedPage("Movies", tabs))
		assertEquals("Home", selectedPage("Watchlist", tabs))
		assertEquals("Home", selectedPage("Gone", tabs))
		assertEquals(SETTINGS_KEY, selectedPage(SETTINGS_KEY, tabs))
	}

	@Test
	fun theSidebarShowsEveryTabAndAPhonesBarWhatItsWidthHolds() {
		assertEquals(TabLayout.NO_LIMIT, tabLimit(WIDE_WIDTH_DP.toFloat()))
		assertEquals(5, tabLimit(WIDE_WIDTH_DP - 1f))
		assertEquals(4, tabLimit(320f))
	}

	@Test
	fun placesAreTheAvailableDestinationsOutsideTheTabsInLayoutOrder() {
		val layout = TabLayout(
			order = listOf(Destination.Home, Destination.Watchlist, Destination.MyRequests, Destination.Movies, Destination.LiveTv),
			shown = setOf(Destination.Home, Destination.Movies, Destination.Shows, Destination.Discover),
		)
		val tabs = layout.tabs(withSeerr)
		assertEquals(
			listOf(Destination.Watchlist, Destination.MyRequests, Destination.LiveTv, Destination.Saved),
			placesOutsideTabs(layout, tabs, withSeerr),
		)
		assertEquals(
			listOf(Destination.Watchlist, Destination.LiveTv, Destination.Saved),
			placesOutsideTabs(layout, layout.tabs(withoutSeerr), withoutSeerr),
		)
	}

	@Test
	fun anOpenedPlaceIsDroppedOnceItIsNoLongerOne() {
		val others = listOf(Destination.Watchlist, Destination.MyRequests)
		assertEquals(Destination.MyRequests, openedPlace("MyRequests", others))
		assertEquals(null, openedPlace("Saved", others))
		assertEquals(null, openedPlace(null, others))
	}

	@Test
	fun openingATabSwitchesToItAndAnUnavailableOneDoesNothing() {
		val tabs = listOf(Destination.Home, Destination.Discover)
		assertEquals(PlaceRoute.Switch(Destination.Discover), routePlace(Destination.Discover, tabs, withoutSeerr))
		assertEquals(PlaceRoute.Open(Destination.Watchlist), routePlace(Destination.Watchlist, tabs, withoutSeerr))
		assertEquals(PlaceRoute.Ignore, routePlace(Destination.MyRequests, tabs, withoutSeerr))
	}
}
