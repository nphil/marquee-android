package com.nphil.marquee.playback

import com.nphil.marquee.core.Marker
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.playback.PlaybackAction.Finish
import com.nphil.marquee.playback.PlaybackAction.Heal
import com.nphil.marquee.playback.PlaybackAction.Release
import com.nphil.marquee.playback.PlaybackAction.Resume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fixture families of `core/docs/PLAYBACK-STATES.md` that reach the Android player, replayed as events on a fake
 * clock. Markers are what Core's `endingCredits` decides for each title; the machine decides what ends it.
 */
class PlaybackReplayTest {
	private val next = PlexItem(ratingKey = "9", title = "Next")

	/** Part C follows the Ending chapter (1234-1323 s), so Core gives no ending credits and nothing there is the end. */
	@Test
	fun apothecaryS2E24CreditsAreNotTheEnd() {
		val length = 1_424_021L
		val replay = Replay(length)
		replay.start(at = 1_234_000)
		for (second in listOf(1_240.0, 1_300.0, 1_322.7, 1_323.5, 1_400.0)) {
			assertNull("no Up Next over $second s", offerAt(second, emptyList(), null, false, false, next))
		}
		replay.jump(1_322_780)
		val heal = replay.end().single() as Heal
		assertEquals(HealReason.PrematureEnd, heal.reason)
		assertEquals("Part C is still to play", 1_322_780, replay.resume(heal).atMs)

		replay.jump(length - 300)
		assertEquals(Finish(length - 300), replay.end().single())
		assertEquals(1, replay.count<Finish>())
	}

	/** A Preview chapter between two credits: the first credits end the item early, the final ones end the title. */
	@Test
	fun opmS1E9PreviewBetweenTwoCreditsIsNotTheEnd() {
		val length = 1_462_100L
		val ending = Marker(start = 1_443_900, end = 1_462_100, isFinal = true)
		val replay = Replay(length)
		replay.start(at = 1_300_000)
		assertNull(offerAt(1_330.0, emptyList(), ending, false, false, next))
		assertNull("the Preview has no countdown", offerAt(1_420.0, emptyList(), ending, false, false, next))
		assertEquals(Offer.UpNext(next), offerAt(1_444.0, emptyList(), ending, false, false, next))

		replay.jump(1_409_000)
		val heal = replay.end().single() as Heal
		replay.resume(heal)
		replay.jump(length - 100)
		assertTrue(replay.end().single() is Finish)
	}

	@Test
	fun lastEpisodeFinishesAndHasNoCountdown() {
		val length = 1_400_000L
		val ending = Marker(start = 1_340_000, end = 1_400_000, isFinal = true)
		assertNull("no episode follows, so no Up Next", offerAt(1_350.0, emptyList(), ending, false, false, null))

		val replay = Replay(length)
		replay.start(at = 1_300_000)
		replay.jump(length)
		assertTrue(replay.end().single() is Finish)
		assertEquals(EndOutcome.Finish, endOutcome(hasNext = false, sleepsAtEnd = false, countdownRunning = false, playsNextAtEnd = true))
	}

	/** After the app was killed the title opens where it was left, and the checkpoint is empty until it has played. */
	@Test
	fun crashResumeOpensWhereTheTitleWasLeft() {
		val replay = Replay(1_400_000)
		replay.send(PlaybackEvent.NewTitle(1))
		assertNull("no place is known before the first start: the server's saved one is used", replay.machine.checkpointMs)
		replay.start(at = 812_000)
		replay.play(5)
		assertEquals(817_000L, replay.machine.checkpointMs)
	}

	/** Headphones out, a call or another app's audio pauses the title; healing never plays over that pause. */
	@Test
	fun bluetoothInterruptionIsNotResumedOverAndAnOutputFailureHeals() {
		val replay = Replay(1_400_000)
		replay.start()
		replay.play(30)
		val heal = replay.fail(HealPlan(HealReason.ItemFailed, replan = false)).single() as Heal
		assertEquals(30_000, heal.atMs)
		assertTrue("the person was playing", replay.resume(heal).play)

		replay.play(3)
		replay.send(PlaybackEvent.PlayChanged(wanted = false, byUser = false))
		assertEquals(33_000L, replay.machine.checkpointMs)
		val again = replay.resume(replay.fail(HealPlan(HealReason.ItemFailed, replan = false)).single() as Heal)
		assertEquals(false, again.play)
	}

	/** A far seek from the picture-in-picture window replaces the stream; the old one's end and failure must not touch it. */
	@Test
	fun pipFarSeekKeepsTheTargetAndIgnoresTheOldStream() {
		val length = 2_400_000L
		val replay = Replay(length)
		replay.start()
		replay.play(100)
		replay.send(PlaybackEvent.PresentationChanged(Presentation.PictureInPicture))
		replay.send(PlaybackEvent.PlayChanged(wanted = false, byUser = true))
		val old = replay.item

		replay.send(PlaybackEvent.SeekRequested(2_000_000))
		replay.replace()
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Ended(old, 100_000)))
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Failed(old, HealPlan(HealReason.Link, false), 100_000)))
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Stopped(old, 100_000)))
		assertEquals(2_000_000L, replay.machine.checkpointMs)

		replay.send(PlaybackEvent.Opened(replay.item, length, 2_000_000))
		replay.jump(2_000_000)
		replay.send(PlaybackEvent.Landed(replay.item, 2_000_000))
		replay.play(5)
		replay.send(PlaybackEvent.PresentationChanged(Presentation.FullScreen))
		val resume = replay.resume(replay.fail().single() as Heal)
		assertEquals(2_005_000, resume.atMs)
		assertEquals("a paused title stays paused", false, resume.play)
		assertEquals(0, replay.count<Release>())
		assertNull(replay.machine.closed)
	}

	@Test
	fun leavingTheAppAndComingBackNeverClosesTheTitle() {
		val replay = Replay(1_400_000)
		replay.start()
		replay.play(10)
		for (presentation in listOf(Presentation.Mini, Presentation.PictureInPicture, Presentation.Background, Presentation.Locked, Presentation.ExternalDisplay, Presentation.FullScreen)) {
			replay.send(PlaybackEvent.PresentationChanged(presentation))
			replay.play(1)
		}
		assertNull(replay.machine.closed)
		assertEquals(16_000L, replay.machine.checkpointMs)
	}
}
