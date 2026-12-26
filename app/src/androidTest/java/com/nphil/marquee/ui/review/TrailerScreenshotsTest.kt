package com.nphil.marquee.ui.review

import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.Destination
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.core.YatteeLink
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.playback.Clips
import com.nphil.marquee.playback.LocalPlaybackHttp
import com.nphil.marquee.playback.SystemAnimations
import com.nphil.marquee.playback.TrailerAutoplay
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.SignedInToFake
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
 * appearances. Plex has a trailer for Wing It! and none for Spring; the video is [Clips.Scope], served by the host the
 * fixture names. The pictures are `trailer-<device>-<appearance>[-state].png`.
 */
@RunWith(Parameterized::class)
class TrailerScreenshotsTest(private val device: Device, private val mode: ThemeMode) {
	@get:Rule(order = 0)
	val app = SignedInToFake()

	@get:Rule(order = 1)
	val animations = SystemAnimations()

	@get:Rule(order = 2)
	val rule = createAndroidComposeRule<ComponentActivity>()

	private val name = "trailer-$device-${mode.name.lowercase()}"

	@Before
	fun setUp() {
		val clip = InstrumentationRegistry.getInstrumentation().context.assets.open(Clips.Scope.file).use { it.readBytes() }
		app.fake.stand = { request -> if (request.host == "trailers.example") FakeReply(200, clip, "video/mp4") else null }
		app.prefer {
			setSidebarExpanded(true)
			setTabLayout(TabLayout(Destination.entries, setOf(Destination.Home, Destination.Library, Destination.Requests, Destination.Search)))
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
		click(hasContentDescription("Wing It!", substring = true) and hasClickAction())
		await(hasContentDescription(Mute))
		rule.saveWindow(name)

		click(hasContentDescription(Mute))
		await(hasContentDescription(Unmute))

		// Full screen and back: the trailer goes on, still muted on the page.
		val trailer = rule.onNode(hasClickLabel("Play full screen")).fetchSemanticsNode()
		rule.runOnUiThread { trailer.config[SemanticsActions.OnClick].action?.invoke() }
		awaitWindows("full screen") { it.size > 1 && it.last().hasWindowFocus() }
		if (device == Device.Phone) {
			Thread.sleep(SettleMillis)
			automation.takeScreenshot().saveScreenshot("$name-full-screen")
		}
		rule.runOnUiThread { tapClose(WindowInspector.getGlobalWindowViews().last()) }
		awaitWindows("the page") { it.size == 1 }
		await(hasContentDescription(Unmute))

		click(hasContentDescription("Back") and hasClickAction())
		click(hasContentDescription("Spring", substring = true) and hasClickAction())
		await(hasText("A shepherd and her dog", substring = true))
		rule.waitUntil("Plex asked about Spring", LoadMillis) { app.fake.requests.any { "matches" in it && "9102" in it } }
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
		click(hasContentDescription("Settings") and hasClickAction())
		val row = hasText("YouTube Trailers") and hasClickAction()
		await(hasText("Account"))
		val lists = rule.onAllNodes(hasScrollToNodeAction())
		repeat(lists.fetchSemanticsNodes().size) { runCatching { lists[it].performScrollToNode(row) } }
		click(row)
		await(hasText("Connected"))
		rule.saveWindow("$name-settings")
	}

	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(if (mode == ThemeMode.Dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, mode)
		rule.setContent {
			CompositionLocalProvider(LocalPlaybackHttp provides app.fake.client) {
				DeviceWindow(device) {
					MarqueeTheme(theme, container.typography) {
						MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = mode), onTheme = {})
					}
				}
			}
		}
	}

	private fun openDiscover() = click(
		SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and (hasText("Discover") or hasContentDescription("Discover")),
	)

	private fun await(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, LoadMillis)

	private fun click(matcher: SemanticsMatcher) {
		await(matcher)
		rule.onAllNodes(matcher).onFirst().performClick()
	}

	private fun hasClickLabel(label: String) = SemanticsMatcher("click label is '$label'") {
		it.config.getOrNull(SemanticsActions.OnClick)?.label == label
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

	private fun tapClose(window: View) {
		val page = (window as ViewGroup).descendants.filterIsInstance<RootForTest>().first()
		val close = page.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).first { hasContentDescription("Close").matches(it) }
		close.config[SemanticsActions.OnClick].action?.invoke()
	}

	companion object {
		/** Long enough for the emulator's first frames, the fixtures' answers and the page's dwell. */
		private const val LoadMillis = 40_000L

		/** The window's own opening animation runs on the system's clock. */
		private const val SettleMillis = 4_000L
		private const val PollMillis = 50L

		private const val Mute = "Mute trailer"
		private const val Unmute = "Unmute trailer"

		@JvmStatic
		@Parameterized.Parameters(name = "{0}-{1}")
		fun cases(): List<Array<Any>> = listOf(Device.Phone, Device.Tablet).flatMap { device -> ThemeMode.entries.map { arrayOf<Any>(device, it) } }
	}
}
