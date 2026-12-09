package com.nphil.marquee.playback

import androidx.media3.common.PlaybackException
import com.nphil.marquee.playback.PlaybackAction.CancelHeal
import com.nphil.marquee.playback.PlaybackAction.Finish
import com.nphil.marquee.playback.PlaybackAction.GiveUp
import com.nphil.marquee.playback.PlaybackAction.Heal
import com.nphil.marquee.playback.PlaybackAction.Release
import com.nphil.marquee.playback.PlaybackAction.Resume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drives a [TitleMachine] on a fake clock the way the player does: one item per stream, a tick a second. */
internal class Replay(private val durationMs: Long) {
	val machine = TitleMachine()
	var now = 0L
	var item = 0
		private set
	var clock = 0L
		private set
	val actions = mutableListOf<PlaybackAction>()

	fun send(event: PlaybackEvent): List<PlaybackAction> = machine.handle(event, now).also { actions += it }

	fun start(at: Long = 0L) {
		item++
		clock = at
		send(PlaybackEvent.NewTitle(item))
		send(PlaybackEvent.Opened(item, durationMs, at))
		send(PlaybackEvent.Landed(item, at))
	}

	/** A new stream of the same title, as a route change or a far seek makes. */
	fun replace(): Int {
		item++
		send(PlaybackEvent.Replaced(item))
		return item
	}

	fun play(seconds: Int) = repeat(seconds) {
		now += 1000
		clock += 1000
		send(PlaybackEvent.Ticked(item, clock, steady = true))
	}

	fun jump(to: Long) {
		clock = to
	}

	fun end(streamMs: Long = 0, canReplan: Boolean = false): List<PlaybackAction> =
		send(PlaybackEvent.Ended(item, clock, streamMs, canReplan))

	fun fail(plan: HealPlan = HealPlan(HealReason.Link, replan = false)): List<PlaybackAction> =
		send(PlaybackEvent.Failed(item, plan, clock))

	/** The wait of [heal] passes and the stream starts again where [Resume] says; it lands at once. */
	fun resume(heal: Heal): Resume {
		now += heal.afterMs
		val resume = send(PlaybackEvent.HealDue(heal.item, heal.attempt)).single() as Resume
		clock = resume.atMs
		if (resume.replan) replace()
		send(PlaybackEvent.Landed(item, clock))
		return resume
	}

	inline fun <reified T : PlaybackAction> count() = actions.count { it is T }
}

class TitleMachineTest {
	private val length = 1_424_000L

	@Test
	fun theEndOfTheItemClosesTheTitleOnlyNearItsLength() {
		val replay = Replay(length)
		replay.start()
		replay.jump(1_320_000)
		val heal = replay.end().single() as Heal
		assertEquals(HealReason.PrematureEnd, heal.reason)
		assertEquals(1_320_000, heal.atMs)
		assertEquals(0, replay.count<Finish>())

		replay.resume(heal)
		replay.jump(length - 1_500)
		assertEquals(listOf<PlaybackAction>(Finish(length - 1_500)), replay.end())
		assertEquals("the end is handed over once", emptyList<PlaybackAction>(), replay.end())
	}

	@Test
	fun aShortTitleEndsWithinHalfOfItsLength() {
		val replay = Replay(3_000)
		replay.start()
		replay.jump(1_000)
		assertTrue(replay.end().single() is Heal)
		val second = Replay(3_000)
		second.start()
		second.jump(1_500)
		assertTrue(second.end().single() is Finish)
	}

	@Test
	fun withoutAKnownLengthTheCurrentItemsEndIsEnough() {
		val replay = Replay(0)
		replay.start()
		replay.jump(40_000)
		assertTrue(replay.end().single() is Finish)
	}

	@Test
	fun aSeekThatHasNotLandedKeepsTheOldStreamsEndFromClosing() {
		val replay = Replay(length)
		replay.start()
		replay.play(10)
		replay.send(PlaybackEvent.SeekRequested(100_000))
		replay.jump(length)
		val heal = replay.end().single() as Heal
		assertEquals("the target, not the old position, is where it resumes", 100_000, heal.atMs)
		assertEquals(0, replay.count<Finish>())
	}

	@Test
	fun aCompleteStreamEndingAtItsOwnLengthFinishesWhateverPlexLists() {
		val replay = Replay(length)
		replay.start()
		replay.jump(length - 60_000)
		assertEquals(Finish(length - 60_000), replay.end(streamMs = length - 60_000).single())
		assertEquals(0, replay.count<Heal>())
	}

	@Test
	fun anEndInTheMiddleOfACompleteStreamIsPremature() {
		val replay = Replay(length)
		replay.start()
		replay.jump(600_000)
		assertTrue(replay.end(streamMs = length).single() is Heal)
	}

	/** The engine knows no length of its own: a stream a minute short of Plex's is healed twice, then it is the end. */
	@Test
	fun anEndThatSurvivesTwoFreshStreamsAtTheSamePlaceIsTheStreamsEnd() {
		val replay = Replay(length)
		replay.start()
		replay.jump(length - 60_000)
		val first = replay.end(canReplan = true).single() as Heal
		assertFalse(first.replan)
		replay.resume(first)
		val second = replay.end(canReplan = true).single() as Heal
		assertTrue("the second try asks for a new session", second.replan)
		replay.resume(second)
		assertEquals(Finish(length - 60_000), replay.end(canReplan = true).single())
		assertEquals(2, replay.count<Heal>())
	}

	@Test
	fun endsAtDifferentPlacesAreNeverTheRepeatRule() {
		val replay = Replay(length)
		replay.start()
		for (place in listOf(600_000L, 700_000L, 800_000L)) {
			replay.jump(place)
			val heal = replay.end().single() as Heal
			assertFalse(heal.replan)
			replay.resume(heal)
		}
		assertEquals(0, replay.count<Finish>())
	}

	@Test
	fun theHostGoingAwayClosesAsSessionEndedOnce() {
		val replay = Replay(length)
		replay.start()
		assertEquals(
			listOf(CancelHeal, Release(CloseReason.SessionEnded)),
			replay.send(PlaybackEvent.CloseRequested(CloseReason.SessionEnded)),
		)
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.CloseRequested(CloseReason.User)))
		assertEquals(CloseReason.SessionEnded, replay.machine.closed)
	}

	@Test
	fun eventsOfAReplacedItemAreIgnored() {
		val replay = Replay(length)
		replay.start()
		val old = replay.item
		replay.replace()
		replay.jump(length)
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Ended(old, length)))
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Failed(old, HealPlan(HealReason.Link, false), 5_000)))
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Stopped(old, 5_000)))
		replay.send(PlaybackEvent.Ticked(old, 9_000_000, steady = true))
		assertNull("a stale tick is no checkpoint", replay.machine.checkpointMs?.takeIf { it > length })
	}

	@Test
	fun aFailureIsHealedAfterOneTwoFourAndEightSecondsThenGivesUp() {
		val replay = Replay(length)
		replay.start(at = 500_000)
		val waits = mutableListOf<Long>()
		var action = replay.fail().single()
		while (action is Heal) {
			waits += action.afterMs
			assertEquals(500_000, action.atMs)
			replay.now += action.afterMs
			replay.send(PlaybackEvent.HealDue(action.item, action.attempt))
			action = replay.fail().single()
		}
		assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L), waits)
		assertEquals(GiveUp(HealReason.Link, 500_000), action)
		assertTrue(replay.machine.waitingForRetry)
	}

	@Test
	fun twentySecondsOfPlayAfterAHealStartTheBackoffAgain() {
		val replay = Replay(length)
		replay.start(at = 100_000)
		replay.resume(replay.fail().single() as Heal)
		replay.resume(replay.fail().single() as Heal)
		assertEquals(2, replay.machine.attempts)
		replay.play(19)
		assertEquals(2, replay.machine.attempts)
		replay.play(1)
		assertEquals(0, replay.machine.attempts)
		assertEquals(1_000L, (replay.fail().single() as Heal).afterMs)
	}

	@Test
	fun retryAfterAGiveUpStartsTheBudgetAgain() {
		val replay = Replay(length)
		replay.start()
		var action = replay.fail().single()
		while (action is Heal) {
			replay.now += action.afterMs
			replay.send(PlaybackEvent.HealDue(action.item, action.attempt))
			action = replay.fail().single()
		}
		replay.send(PlaybackEvent.RetryPressed)
		assertFalse(replay.machine.waitingForRetry)
		assertEquals(1, (replay.fail().single() as Heal).attempt)
	}

	@Test
	fun aPausedTitleStaysPausedThroughRecovery() {
		val replay = Replay(length)
		replay.start(at = 60_000)
		replay.send(PlaybackEvent.PlayChanged(wanted = false, byUser = true))
		val resume = replay.resume(replay.fail().single() as Heal)
		assertFalse(resume.play)
		replay.send(PlaybackEvent.PlayChanged(wanted = true, byUser = true))
		assertTrue(replay.resume(replay.fail().single() as Heal).play)
	}

	@Test
	fun aNewerSeekBeatsTheCheckpointOfARecoveryInProgress() {
		val replay = Replay(length)
		replay.start(at = 500_000)
		val heal = replay.fail().single() as Heal
		replay.send(PlaybackEvent.SeekRequested(100_000))
		replay.now += heal.afterMs
		assertEquals(100_000, (replay.send(PlaybackEvent.HealDue(heal.item, heal.attempt)).single() as Resume).atMs)
	}

	@Test
	fun closeBeatsARecoveryAndHappensOnce() {
		val replay = Replay(length)
		replay.start()
		val heal = replay.fail().single() as Heal
		assertEquals(
			listOf(CancelHeal, Release(CloseReason.User)),
			replay.send(PlaybackEvent.CloseRequested(CloseReason.User)),
		)
		assertEquals(CloseReason.User, replay.machine.closed)
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.HealDue(heal.item, heal.attempt)))
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.CloseRequested(CloseReason.TitleEnd)))
		replay.jump(length)
		assertEquals(emptyList<PlaybackAction>(), replay.end())
		assertEquals(CloseReason.User, replay.machine.closed)
	}

	@Test
	fun noPresentationCloses() {
		val replay = Replay(length)
		replay.start()
		for (presentation in Presentation.entries) {
			assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.PresentationChanged(presentation)))
		}
		assertNull(replay.machine.closed)
	}

	@Test
	fun theEngineReportingOneFailureTwiceIsOneAttempt() {
		val replay = Replay(length)
		replay.start(at = 30_000)
		assertTrue(replay.fail().single() is Heal)
		assertEquals(emptyList<PlaybackAction>(), replay.send(PlaybackEvent.Stopped(replay.item, 30_000)))
		assertEquals(emptyList<PlaybackAction>(), replay.end())
		assertEquals(1, replay.machine.attempts)
	}

	@Test
	fun anEngineThatStoppedByItselfResumesAtTheCheckpoint() {
		val replay = Replay(length)
		replay.start()
		replay.play(42)
		val heal = replay.send(PlaybackEvent.Stopped(replay.item, replay.clock)).single() as Heal
		assertEquals(HealReason.EngineStopped, heal.reason)
		assertEquals(42_000, replay.resume(heal).atMs)
	}

	@Test
	fun aNewTitleForgetsTheLastOnesCheckpointAndBudget() {
		val replay = Replay(length)
		replay.start(at = 700_000)
		replay.fail()
		replay.send(PlaybackEvent.NewTitle(replay.item + 1))
		assertNull("before the title has played, no place is known", replay.machine.checkpointMs)
		assertEquals(0, replay.machine.attempts)
		assertFalse(replay.machine.recovering)
	}

	@Test
	fun theErrorsAHealCoversAreTheLinksAndTheDevicesOutput() {
		val link = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
		assertEquals(HealPlan(HealReason.Link, false), healPlan(link, null, hls = true, canFallBack = true))
		assertEquals(HealPlan(HealReason.SessionLost, true), healPlan(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404, hls = true, canFallBack = true))
		assertNull("a file's 404 is not a lost conversion", healPlan(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 404, hls = false, canFallBack = true))
		assertNull(healPlan(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403, hls = true, canFallBack = true))
		assertEquals(
			HealPlan(HealReason.ItemFailed, false),
			healPlan(PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED, null, hls = false, canFallBack = true),
		)
		assertNull("an unsupported file is permanent", healPlan(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, null, hls = false, canFallBack = false))
	}

	@Test
	fun aDecoderFailureGoesToTheServersConversionFirstThenHeals() {
		val code = PlaybackException.ERROR_CODE_DECODING_FAILED
		assertNull(healPlan(code, null, hls = false, canFallBack = true))
		assertEquals(HealPlan(HealReason.ItemFailed, false), healPlan(code, null, hls = true, canFallBack = false))
	}

	@Test
	fun aTitleGoesOnOnlyWhenOneFollowsAndTheCountdownOrTheRuleSaysSo() {
		assertEquals(EndOutcome.Finish, endOutcome(hasNext = false, sleepsAtEnd = false, countdownRunning = true, playsNextAtEnd = true))
		assertEquals(EndOutcome.Finish, endOutcome(hasNext = true, sleepsAtEnd = true, countdownRunning = true, playsNextAtEnd = true))
		assertEquals(EndOutcome.Advance, endOutcome(hasNext = true, sleepsAtEnd = false, countdownRunning = true, playsNextAtEnd = false))
		assertEquals(EndOutcome.Advance, endOutcome(hasNext = true, sleepsAtEnd = false, countdownRunning = false, playsNextAtEnd = true))
		assertEquals(EndOutcome.Finish, endOutcome(hasNext = true, sleepsAtEnd = false, countdownRunning = false, playsNextAtEnd = false))
	}
}
