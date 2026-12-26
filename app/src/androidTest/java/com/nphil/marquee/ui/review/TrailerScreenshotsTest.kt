package com.nphil.marquee.ui.review

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.core.YatteeLink
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.playback.Clips
import com.nphil.marquee.playback.LocalPlaybackHttp
import com.nphil.marquee.playback.Strip
import com.nphil.marquee.playback.SystemAnimations
import com.nphil.marquee.playback.TrailerAutoplay
import com.nphil.marquee.playback.centre
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceDisplay
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.WholeWindow
import com.nphil.marquee.testing.hasClickLabel
import com.nphil.marquee.testing.saveScreenshot
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Online trailers on the pages of titles to request, and their settings page, on the emulator in both windows and both
 * appearances. Plex has a trailer for Wing It! and none for The Velvet Vault; the video is [Clips.Scope], served by the host the
 * fixture names. The pictures are `trailer-<device>-<appearance>[-state].png`.
 */
@RunWith(Parameterized::class)
class TrailerScreenshotsTest(private val device: Device, private val mode: ThemeMode) {
	/** Full screen hides the system's bars. In a window scaled to the emulator's that would change the density, and open it anew each time. */
	@get:Rule(order = 0)
	val display = DeviceDisplay(device)

	@get:Rule(order = 1)
	val app = SignedInToFake()

	@get:Rule(order = 2)
	val animations = SystemAnimations()

	@get:Rule(order = 3)
	val rule = createAndroidComposeRule<ComponentActivity>()

	private val drive by lazy { AppDrive(rule, device) }
	private val name = "trailer-$device-${mode.name.lowercase()}"

	@Before
	fun setUp() {
		val clip = InstrumentationRegistry.getInstrumentation().context.assets.open(Clips.Scope.file).use { it.readBytes() }
		app.fake.stand = { request -> if (request.host == "trailers.example") FakeReply(200, clip, "video/mp4") else null }
		app.prefer {
			setSidebarExpanded(true)
			setTabLayout(TabLayout.standard)
		}
		app.container.trailers.muteChoice = null
		runBlocking {
			// Core accepts a key of 16 to 128 characters.
			app.container.seerr.save("http://seerr.local:5055", "k".repeat(40))
			app.container.seerr.setVerified(true)
			app.container.seerr.setOn(true)
		}
	}

	@After
	fun tearDown() {
		app.prefer { setTabLayout(TabLayout.standard) }
		app.container.trailers.muteChoice = null
		runBlocking {
			app.container.seerr.forget()
			app.container.seerr.setOn(false)
			app.container.yattee.save(null)
			app.container.yattee.turn(false)
		}
	}

	@Test
	fun aTitleToRequestPlaysPlexsTrailer() {
		show()
		openDiscover()
		val wing = hasContentDescription("Wing It!", substring = true) and hasClickAction()
		drive.reveal(wing)
		click(wing)
		await(hasContentDescription(Mute))
		rule.saveWindow(name)

		click(hasContentDescription(Mute))
		await(hasContentDescription(Unmute))

		// Full screen and back: the trailer goes on, still muted on the page.
		val trailer = rule.onNode(hasClickLabel("Play full screen")).fetchSemanticsNode()
		rule.runOnUiThread { trailer.config[SemanticsActions.OnClick].action?.invoke() }
		awaitWindows("full screen") { it.size > 1 && it.last().hasWindowFocus() }
		var screen: Bitmap? = null
		awaitWindows("the video full screen") {
			// Null when the emulator was too busy to answer.
			screen = automation.takeScreenshot()
			(screen?.centre()?.mean ?: 0f) >= Strip.MinMean
		}
		checkNotNull(screen).saveScreenshot("$name-full-screen")
		awaitWindows("the close button") { windows ->
			var tapped = false
			rule.runOnUiThread { tapped = tapClose(windows.last()) }
			tapped
		}
		awaitWindows("the page") { it.size == 1 }
		await(hasContentDescription(Unmute))

		click(hasContentDescription("Back") and hasClickAction())
		val vault = hasContentDescription("The Velvet Vault", substring = true) and hasClickAction()
		drive.reveal(vault)
		click(vault)
		await(hasText("Three upholsterers discover", substring = true))
		rule.waitUntil("Plex asked about The Velvet Vault", LoadMillis) { app.fake.requests.any { "matches" in it && "9130" in it } }
		app.art.awaitSettled(rule)
		rule.mainClock.advanceTimeBy(TrailerAutoplay.dwell.inWholeMilliseconds * 2)
		rule.waitForIdle()
		assertTrue("a trailer control without a trailer", rule.onAllNodes(hasContentDescription(Unmute)).fetchSemanticsNodes().isEmpty())
		rule.saveWindow("$name-none")
	}

	@Test
	fun theSettingsPageSaysTheServerAnswers() {
		runBlocking {
			app.container.yattee.save(YatteeLink("https://yattee.local", "viewer", "fake-password"))
			app.container.yattee.turn(true)
		}
		show()
		drive.settingsPage("YouTube Trailers")
		await(hasText("Connected"))
		rule.saveWindow("$name-settings")
	}

	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(if (mode == ThemeMode.Dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, mode)
		rule.setContent {
			CompositionLocalProvider(LocalPlaybackHttp provides app.fake.client) {
				WholeWindow {
					MarqueeTheme(theme, container.typography) {
						MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = mode), onTheme = {})
					}
				}
			}
		}
	}

	private fun openDiscover() = drive.place("Discover")

	private fun await(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, LoadMillis)

	private fun click(matcher: SemanticsMatcher) {
		await(matcher)
		rule.onAllNodes(matcher).onFirst().performClick()
	}

	private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

	/**
	 * Full screen the emulator draws too slowly for the main thread to ever go idle, which every search on [rule] waits
	 * for. The app's windows can be read without that; the clock is stepped by hand.
	 */
	private fun awaitWindows(what: String, condition: (List<View>) -> Boolean) {
		val end = SystemClock.uptimeMillis() + LoadMillis
		while (!condition(WindowInspector.getGlobalWindowViews())) {
			check(SystemClock.uptimeMillis() < end) { "$what did not show" }
			rule.mainClock.advanceTimeByFrame()
			Thread.sleep(PollMillis)
		}
	}

	/** Whether [window] had its close button to tap: turning the phone replaces the window, and a new one has nothing yet. */
	private fun tapClose(window: View): Boolean {
		if (!window.isAttachedToWindow) return false
		val page = (window as? ViewGroup)?.descendants?.filterIsInstance<RootForTest>()?.firstOrNull() ?: return false
		val close = page.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { hasContentDescription("Close").matches(it) }
		return close?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true
	}

	companion object {
		/** Long enough for the emulator's first frames, the fixtures' answers and the page's dwell. */
		private const val LoadMillis = 40_000L

		private const val PollMillis = 50L

		private const val Mute = "Mute trailer"
		private const val Unmute = "Unmute trailer"

		@JvmStatic
		@Parameterized.Parameters(name = "{0}-{1}")
		fun cases(): List<Array<Any>> = listOf(Device.Phone, Device.Tablet).flatMap { device -> ThemeMode.entries.map { arrayOf<Any>(device, it) } }
	}
}
