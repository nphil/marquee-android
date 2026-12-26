package com.nphil.marquee.ui.detail

import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestReport.Step
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrBadge
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrSeason
import com.nphil.marquee.core.SeerrStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleWordsTest {
	private val movie = RequestSubject(SeerrKind.Movie, 603)
	private val clock = TitleClock(moment = { "at $it" }, exact = { "Today $it" }, day = { "day $it" })

	private fun report(state: RequestState, kind: SeerrKind = SeerrKind.Movie, download: RequestReport.Progress? = null) =
		RequestReport(kind, 603, state, title = "", download = download)

	private fun badge(name: String, requestedAt: Double? = null) = SeerrStatus(SeerrBadge(name, name), requestedAt = requestedAt)

	@Test
	fun aRequestJustSentShowsBeforeAnyoneElseKnowsOfIt() {
		assertNull(underway(movie, null, null, sent = false))
		assertEquals(RequestState.Requested, underway(movie, null, null, sent = true)?.state)
		assertEquals(RequestState.Requested, underway(movie, null, report(RequestState.NotRequested), sent = true)?.state)
		assertEquals(RequestState.Requested, underway(movie, badge("declined"), null, sent = true)?.state)
		assertNull(underway(movie, badge("declined"), null, sent = false))
	}

	@Test
	fun theAppsBehindSeerrOutrankItsOwnWord() {
		assertEquals(RequestState.AwaitingApproval, underway(movie, badge("pending"), null, sent = false)?.state)
		val downloading = report(RequestState.Downloading)
		assertEquals(downloading, underway(movie, badge("processing"), downloading, sent = false))
	}

	@Test
	fun aSeriesPartlyThereIsOnItsWayOnlyWhileTheRestWasAskedFor() {
		assertNull(underway(movie, badge("partiallyAvailable"), null, sent = false))
		assertEquals(RequestState.PartlyAvailable, underway(movie, badge("partiallyAvailable", requestedAt = 5.0), null, sent = false)?.state)
	}

	@Test
	fun theButtonFillsOnlyToARealPercentage() {
		fun progress(phase: String, percent: Int? = null) = report(RequestState.Downloading, download = RequestReport.Progress(phase, percent = percent))
		assertEquals(0.62f, TitleWords.fill(progress("downloading", 62)))
		assertNull(TitleWords.fill(progress("queued", 0)))
		assertNull(TitleWords.fill(progress("finishing", 100)))
		assertEquals(StatusFace.Finishing, TitleWords.face(progress("importing")))
		assertEquals(StatusFace.Requested, TitleWords.face(report(RequestState.WaitingForRelease)))
	}

	@Test
	fun theLineSaysOnlyWhatIsKnown() {
		assertEquals("Looking for a copy", TitleWords.line(report(RequestState.Searching), searches = true))
		assertEquals("Seerr has the request", TitleWords.line(report(RequestState.Requested), searches = false))
		assertEquals("Radarr can’t be reached", TitleWords.line(report(RequestState.Searching).copy(unreachable = "Radarr"), searches = true))
		val download = RequestReport.Progress("downloading", percent = 62, secondsLeft = 1_050.0)
		assertEquals("62 % · about 18 min left", TitleWords.line(report(RequestState.Downloading, download = download), searches = true))
		assertEquals("Paused at 40 %", TitleWords.line(report(RequestState.Downloading, download = RequestReport.Progress("paused", percent = 40)), searches = true))
	}

	@Test
	fun theStepsCarryTheirTimesAndTheCopyThatWasFound() {
		val steps = listOf(
			Step(Step.Kind.Requested, Step.State.Done), Step(Step.Kind.Found, Step.State.Done), Step(Step.Kind.Downloaded, Step.State.Now),
		)
		val report = report(
			RequestState.Downloading,
			download = RequestReport.Progress("downloading", percent = 62, bytesTotal = 8_600_000_000, quality = "Bluray-1080p"),
		).copy(steps = steps)
		val rows = TitleWords.steps(report, SeerrStatus(SeerrBadge("processing", ""), requestedBy = "Sam", requestedAt = 7.0), clock)
		assertEquals(listOf("Requested by Sam", "Found", "Downloading"), rows.map { it.text })
		assertEquals("at 7.0", rows[0].fact)
		assertEquals("1080p", rows[1].fact?.substringBefore(" ·"))
		assertEquals("62 %", rows[2].fact)
	}

	@Test
	fun theLastSearchIsToldOnlyWhileACopyIsLookedFor() {
		assertEquals(listOf(Figure("Today 9.0", "Last search")), TitleWords.figures(report(RequestState.Searching).copy(date = 9.0), clock))
		assertEquals(emptyList<Figure>(), TitleWords.figures(report(RequestState.WaitingForRelease).copy(date = 9.0), clock))
	}

	@Test
	fun theSeasonsPickedAreCountedInWords() {
		fun season(number: Int, open: Boolean = true) = SeerrSeason(number, "", 8, badge = if (open) null else SeerrBadge("available", "Available"))
		val all = listOf(season(1), season(2), season(3))
		assertEquals("All seasons · 24 episodes", TitleWords.seasons(all, emptySet()))
		assertEquals("Season 1 · 8 episodes", TitleWords.seasons(all, setOf(1)))
		assertEquals("Seasons 1, 3 · 16 episodes", TitleWords.seasons(all, setOf(1, 3)))
		assertEquals("All 2 missing seasons · 16 episodes", TitleWords.seasons(listOf(season(1, open = false), season(2), season(3)), emptySet()))
		assertEquals("The missing season · 8 episodes", TitleWords.seasons(listOf(season(1, open = false), season(2)), emptySet()))
	}

	@Test
	fun pickingEveryOpenSeasonIsPickingAll() {
		assertEquals(setOf(1), TitleWords.toggled(emptySet(), 1, setOf(1, 2)))
		assertEquals(emptySet<Int>(), TitleWords.toggled(setOf(1), 2, setOf(1, 2)))
		assertEquals(emptySet<Int>(), TitleWords.toggled(setOf(1), 1, setOf(1, 2)))
	}
}
