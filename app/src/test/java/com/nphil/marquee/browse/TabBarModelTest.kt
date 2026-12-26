package com.nphil.marquee.browse

import com.nphil.marquee.core.Destination
import com.nphil.marquee.core.TabLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TabBarModelTest {
	@Test
	fun aRowMovesToWhereItIsPutAndAMoveOutsideTheRowsChangesNothing() {
		val layout = TabLayout.standard
		val last = layout.order.lastIndex
		assertEquals(
			listOf(Destination.Home, Destination.Saved, Destination.Movies, Destination.Shows),
			layout.movedRow(from = last, to = 1).order.take(4),
		)
		assertSame(layout, layout.movedRow(from = 0, to = last + 1))
		assertSame(layout, layout.movedRow(from = -1, to = 0))
		assertSame(layout, layout.movedRow(from = 2, to = 2))
	}

	@Test
	fun aRowSaysWhatItsPlaceNeedsWhileItIsUnavailable() {
		assertEquals("Needs Seerr, set up in Settings.", tabNote(Destination.MyRequests, available = false))
		assertEquals("Otherwise on Discover.", tabNote(Destination.MyRequests, available = true))
	}
}
