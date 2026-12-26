package com.nphil.marquee.ui.discover

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceDisplay
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.connectServices
import com.nphil.marquee.testing.disconnectServices
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.testing.WholeWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** The pages of Discover in the windows, themes and text sizes [DiscoverJobsTest] does not go through. */
@RunWith(Parameterized::class)
class DiscoverLooksTest(private val look: Look) {
	@get:Rule(order = 0)
	val display = DeviceDisplay(look.device, look.fontScale)

	@get:Rule(order = 1)
	val app = SignedInToFake()

	@get:Rule(order = 2)
	val rule = createComposeRule()

	private val drive by lazy { AppDrive(rule, look.device) }

	@Before
	fun setUp() {
		app.connectServices()
		app.prefer {
			setTabLayout(TabLayout.standard)
			setSidebarExpanded(false)
		}
	}

	@After
	fun tearDown() = app.disconnectServices()

	@Test
	fun landingResultsAndRefine() = with(drive) {
		show()
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		await(hasContentDescription("Getting 62 %", substring = true))
		save("landing")
		click(hasTestTag(FinderTags.Moods))
		reveal(hasText("Heists") and hasClickAction())
		click(hasText("Heists") and hasClickAction())
		await(hasContentDescription("The Velvet Vault", substring = true))
		awaitScores("The Velvet Vault", "A Perfectly Good Alibi", "Last Train to Monte Verde", "The Paper Diamond", "Quiet Hands", "The Understudy Job")
		save("results")
		click(hasTestTag(FinderTags.Refine))
		await(hasTestTag("refine.Genre"))
		saveScreen("discover-$look-refine")
		back()
		place("Movies")
		click(hasTestTag(FinderTags.Moods))
		click(hasText("Cosy") and hasClickAction())
		await(hasContentDescription("Remove Cosy"))
		reveal(hasText("More to download", substring = true))
		awaitScores("The Teapot Year", "Rain on Sunday")
		save("cosy")
	}

	@Test
	fun titlePages() = with(drive) {
		show()
		place("Discover")
		click(hasTestTag("request.movie/9103"))
		await(hasTestTag("title.status") and hasStateDescription("62 percent"))
		save("downloading", "title")
		click(hasTestTag("title.status"))
		await(hasText("Live from NZBGet"))
		save("downloading-open", "title")
		back()
		val wing = hasContentDescription("Wing It!", substring = true) and hasClickAction()
		reveal(wing)
		click(wing)
		await(hasText("Download") and hasClickAction())
		save("to-download", "title")
		back()
		place("Movies")
		click(hasContentDescription("Big Buck Bunny", substring = true) and hasClickAction())
		await(hasText("Play") and hasClickAction())
		save("library-film", "title")
		back()
		place("TV Shows")
		click(hasContentDescription("Caminandes", substring = true) and hasClickAction())
		await((hasText("Play") or hasText("Resume")) and hasClickAction())
		save("library-series", "title")
	}

	private fun save(state: String, page: String = "discover") {
		app.art.awaitSettled(rule)
		rule.saveWindow("$page-$look-$state")
	}

	/** The ratings under those of [titles] that are on screen: they come a moment after the posters. */
	private fun awaitScores(vararg titles: String) = rule.waitUntil(20_000) {
		titles.all { title ->
			val poster = hasContentDescription("$title, ", substring = true)
			rule.onAllNodes(poster).fetchSemanticsNodes().size == rule.onAllNodes(poster and hasContentDescription("critics", substring = true)).fetchSemanticsNodes().size
		}
	}

	private fun show() {
		val container = app.container
		val mode = look.mode
		val theme = container.themes.resolve(if (mode == ThemeMode.Dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, mode)
		rule.setContent {
			WholeWindow {
				MarqueeTheme(theme, container.typography) { MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = mode), onTheme = {}) }
			}
		}
	}

	enum class Look(val device: Device, val mode: ThemeMode, val fontScale: Float = 1f) {
		TabletLight(Device.Tablet, ThemeMode.Light),
		PortraitDark(Device.TabletPortrait, ThemeMode.Dark),
		PortraitLight(Device.TabletPortrait, ThemeMode.Light),
		PhoneDark(Device.Phone, ThemeMode.Dark),
		TabletLargest(Device.Tablet, ThemeMode.Dark, 2f),
		PhoneLargest(Device.Phone, ThemeMode.Light, 2f),
		;

		override fun toString() = device.file + (if (fontScale > 1f) "-largest" else "-${mode.name.lowercase()}")
	}

	companion object {
		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun looks() = Look.entries
	}
}
