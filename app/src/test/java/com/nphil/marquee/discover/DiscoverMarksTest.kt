package com.nphil.marquee.discover

import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverMarksTest {
	private fun title(id: Int, watched: Boolean? = null) = SeerrTitle("movie/$id", SeerrKind.Movie, id, "Title $id", watched = watched)
	private fun mark(id: Int, reason: DiscoverMark.Reason) = DiscoverMark(SeerrKind.Movie, id, "Title $id", reason = reason, date = 0.0)

	@Test
	fun notInterestedHidesAlwaysAndWatchedOnlyWhereWatchedTitlesAreHidden() {
		val marks = DiscoverMarks().adding(mark(1, DiscoverMark.Reason.NotInterested)).adding(mark(2, DiscoverMark.Reason.Watched))
		assertTrue(marks.hides(title(1), hideWatched = false))
		assertFalse(marks.hides(title(2), hideWatched = false))
		assertTrue(marks.hides(title(2), hideWatched = true))
		assertTrue(marks.hides(title(3, watched = true), hideWatched = true))
		assertFalse(marks.removing("movie/1").hides(title(1), hideWatched = true))
	}

	@Test
	fun theNewestMarksAreKeptAndDamagedTextIsNone() {
		val full = (1..DiscoverMarks.LIMIT + 1).fold(DiscoverMarks()) { marks, id -> marks.adding(mark(id, DiscoverMark.Reason.Watched)) }
		val again = DiscoverMarks.decode(full.encode())
		assertEquals(full, again)
		assertEquals(DiscoverMarks.LIMIT, again.marks.size)
		assertFalse(again.hides(title(1), hideWatched = true))
		assertEquals(DiscoverMarks(), DiscoverMarks.decode("not json"))
	}
}
