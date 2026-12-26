package com.nphil.marquee.playback

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.Film
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.saveScreenshot
import com.nphil.marquee.ui.AppNavigation
import com.nphil.marquee.ui.Navigator
import com.nphil.marquee.ui.detail.HeroTag
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeMode
import com.nphil.marquee.ui.theme.lucent
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A trailer starting on a title page on the emulator, filmed frame by frame: the real [AppNavigation] and the page of
 * Elephants Dream over the fake Plex of core/UITests/FakePlex, with a stand-in for the tabs. The fake serves the
 * letterboxed [Clips.Scope] as the movie's trailer, so the trailer is the real one end to end: the page's dwell, the
 * player over the fake's HTTP, the decoder, and the picture over the page's art. The profile plays no trailers until the
 * page is still, so the dwell starts under a clock the test moves: a frame at a time once the player view exists. Each
 * shot shows the art alone, the video's first frame, or the cross-fade to its end. The numbered contact sheet marks the
 * frame the picture began to show in red.
 *
 * The art is seen first and nothing is drawn over it until the picture shows: no flash of black or of a shutter. The
 * picture fades in rather than cutting in. When it has, the letterbox is cropped away and the hero is picture to every
 * edge that does not fade into the page.
 */
@RunWith(AndroidJUnit4::class)
class TrailerStartTest {
	@get:Rule(order = 0)
	val app = SignedInToFake(trailer = Clips.Scope.file)

	@get:Rule(order = 1)
	val animations = SystemAnimations()

	@get:Rule(order = 2)
	val rule = createAndroidComposeRule<ComponentActivity>()

	private val probe = HeroProbe(rule, HeroTag)
	private val film = Film(TileWidth)

	@After
	fun startTheClockAgain() {
		rule.mainClock.autoAdvance = true
		playTrailers(true)
	}

	@Test
	fun aLetterboxedTrailerFadesInOverThePagesArtAndFillsItsHero() {
		playTrailers(false)
		show()
		rule.onNodeWithText("Open Elephants Dream").performClick()
		awaitPage()
		probe.await("the page's hero", LoadMillis) { rule.onAllNodesWithTag(HeroTag).fetchSemanticsNodes().isNotEmpty() }
		rule.waitForIdle()
		awaitStill()
		// Until here the clock ran as fast as the emulator allowed. On a slow one a trailer that was allowed from the start
		// played to its end while the page settled, and none came again.
		rule.mainClock.autoAdvance = false
		val quiet = Film()
		probe.shoot(film, quiet) {}
		playTrailers(true)
		awaitTrailer()

		val shownAt = probe.filmFade(film, quiet, ArtFrames, FadeFrames, FilmMillis)
		val sheet = film.contactSheet(Columns, shownAt)
		sheet.saveScreenshot("trailer-start-page-letterbox")
		sheet.recycle()

		val report = "the picture showed at frame $shownAt of ${film.size}; place per frame: $film"
		assertTrue("the picture never showed. $report", shownAt >= 0)
		assertTrue("the hero moved ${quiet.reach} from the art before the picture showed: something was drawn over it. $report", quiet.reach <= QuietGap)
		assertTrue("the picture cut in, ${film.biggestStep} of the way in one frame. $report", film.biggestStep <= BiggestStep)
		assertTrue("the picture went back ${film.biggestStepBack} of the way in one frame. $report", film.biggestStepBack <= BiggestStepBack)
		assertTrue("the hero is only ${film.leftover} from the art after the fade: the picture did not take its place. $report", film.leftover >= Replaced)
		probe.assertBars("the letterbox on the title page", Clips.Scope.bars, probe.picture().bars)
		probe.shoot { hero ->
			// The hero fades into the page at its start, where the text stands, and at its foot.
			val clear = Bitmap.createBitmap(hero, hero.width * 3 / 5, 0, hero.width - hero.width * 3 / 5, hero.height * 11 / 20)
			probe.assertFilled("the title page's hero", clear, Inset)
		}
	}

	private fun playTrailers(on: Boolean) = app.prefer { profile ->
		app.container.settings.updatePlayback(profile) { it.copy(playsTrailers = on) }
	}

	/** The page has its title and its watched toggle: the details have arrived and the loading placeholders are gone. */
	private fun awaitPage() {
		probe.await("the page's title and its watched toggle", LoadMillis) {
			rule.onAllNodes(hasText("Elephants Dream") and isHeading()).fetchSemanticsNodes().isNotEmpty() &&
				rule.onAllNodes(hasContentDescription("Mark watched") or hasContentDescription("Mark unwatched")).fetchSemanticsNodes().isNotEmpty()
		}
	}

	/** Advances the dwell without waiting for Android to draw after each tick. */
	private fun awaitTrailer() {
		probe.await("the trailer view to mount", LoadMillis) {
			if (probe.state() != null) return@await true
			// A bulk step runs on the UI thread. The newly mounted player's first-frame callback cannot
			// run until the step returns, so the fade still starts under the frame-by-frame clock.
			rule.mainClock.advanceTimeBy(TrailerAutoplay.dwell.inWholeMilliseconds)
			false
		}
	}

	/**
	 * Waits until two shots a moment apart match: the art has arrived and nothing is moving. The art loader's counters
	 * never settled on the CI emulator, so the screen itself is the judge. A page that never goes still is filmed as it is.
	 */
	private fun awaitStill() {
		val end = System.currentTimeMillis() + LoadMillis
		do {
			val shots = Film()
			probe.shoot(shots) {}
			Thread.sleep(StillMillis)
			rule.waitForIdle()
			probe.shoot(shots) {}
		} while (shots.reach > StillGap && System.currentTimeMillis() < end)
	}

	/** The app's themed canvas with [AppNavigation] over a stand-in for the tabs, in a tablet's window, where the text stands beside the hero. */
	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(LucentTheme.DEFAULT_DARK, ThemeMode.Dark)
		rule.setContent {
			// The app's own client cannot reach the fake server; the fake's can.
			CompositionLocalProvider(LocalPlaybackHttp provides app.fake.client) {
				DeviceWindow(Device.Tablet) {
					MarqueeTheme(theme, container.typography) {
						Box(Modifier.fillMaxSize().background(lucent.canvas)) {
							AppNavigation(container) { navigator -> Tabs(navigator) }
						}
					}
				}
			}
		}
	}

	@Composable
	private fun Tabs(navigator: Navigator) {
		Button(onClick = { navigator.openItem(ElephantsDreamKey) }) { Text("Open Elephants Dream") }
	}

	private companion object {
		/** Long enough for the emulator's first frames, the fixtures' answers and the page's two-second dwell. */
		const val LoadMillis = 40_000L

		/** The filming itself: the decoder's start, and a shot of every frame of the fade. */
		const val FilmMillis = 40_000L

		/** Two shots this far apart in real time, and this close in the picture, make a page still. */
		const val StillMillis = 300L
		const val StillGap = 0.001f

		const val TileWidth = 240
		const val Columns = 6
		const val ElephantsDreamKey = "105"

		/** The fade takes 400 ms, 25 frames of 16 ms; the rest show it done. */
		const val FadeFrames = 32

		/** Shots of the art alone the film opens with, the one taken before the trailer started included. */
		const val ArtFrames = 4

		/** Pixels in from the hero's edge that are not looked at. */
		const val Inset = 2

		/** How far the hero may move from the art alone before the picture starts to show. */
		const val QuietGap = 0.03f

		/** How far from the art the hero must be once the picture has faded in: the picture has taken its place. It was 0.38 to 0.40 on the CI emulator. */
		const val Replaced = 0.15f

		// A 400 ms ease moves at most about 0.11 of the way in a frame of 16 ms; a cut moves all of it in one.
		const val BiggestStep = 0.2f
		const val BiggestStepBack = 0.1f
	}
}
