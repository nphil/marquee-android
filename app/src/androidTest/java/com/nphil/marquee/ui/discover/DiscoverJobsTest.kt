package com.nphil.marquee.ui.discover

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.fakeplex.router.FakeReply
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * What a person comes to Discover for, each from start to end over the fake Plex, Seerr, Radarr, Sonarr, NZBGet and
 * MDBList. The pictures are `discover-<device>-<state>.png`; the tablet's are dark, the phone's light.
 */
@RunWith(Parameterized::class)
class DiscoverJobsTest(private val device: Device) {
	@get:Rule(order = 0)
	val display = DeviceDisplay(device)

	@get:Rule(order = 1)
	val app = SignedInToFake()

	@get:Rule(order = 2)
	val rule = createComposeRule()

	private val drive by lazy { AppDrive(rule, device) }
	private val mode = if (device == Device.Phone) ThemeMode.Light else ThemeMode.Dark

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
	fun aNinetiesHeistComedyFromMoviesToItsRequest() = with(drive) {
		show()
		place("Movies")
		await(hasContentDescription("Big Buck Bunny", substring = true))
		click(hasTestTag(FinderTags.Refine))
		pick("Genre", "Comedy")
		pick("Years", "1990s")
		pick("Themes", "Heist")
		await(hasTestTag("refine.Genre"))
		saveScreen("discover-$device-refine")
		back()
		for (chip in listOf("Comedy", "1990s", "Heist")) await(hasContentDescription("Remove $chip"))
		await(hasText("Nothing in your library matches."))
		await(hasText("More to download", substring = true))
		await(poster("The Velvet Vault"))
		save("heist")

		hold(poster("The Velvet Vault"))
		await(hasText("Download") and hasClickAction())
		saveScreen("discover-$device-hold")
		click(hasText("Download") and hasClickAction())
		await(hasText("Requested The Velvet Vault"))
		assertTrue("Seerr was not asked", app.fake.requestsTo("/api/v1/request", "POST", "seerr.local").isNotEmpty())

		click(hasTestTag(FinderTags.Clear))
		awaitGone(hasContentDescription("Remove Comedy"))
		place("Discover")
		await(hasTestTag("request.movie/9130"))
	}

	@Test
	fun homeHasNothingToFindWithAndShowsNoFilterOfAnotherPage() = with(drive) {
		show()
		place("Movies")
		click(hasTestTag(FinderTags.Moods))
		click(hasText("Cosy") and hasClickAction())
		await(hasContentDescription("Remove Cosy"))
		place("Home")
		await(hasText("Continue Watching"))
		for (control in listOf(FinderTags.Search, FinderTags.Refine, FinderTags.Moods, FinderTags.Clear)) {
			rule.onAllNodes(hasTestTag(control)).assertCountEquals(0)
		}
		rule.onAllNodes(hasContentDescription("Remove Cosy")).assertCountEquals(0)
		save("home")
		place("Movies")
		await(hasContentDescription("Remove Cosy"))
	}

	@Test
	fun somethingCosyFromTheLibrary() = with(drive) {
		show()
		place("Movies")
		await(hasContentDescription("Big Buck Bunny", substring = true))
		click(hasTestTag(FinderTags.Moods))
		await(hasText("Cosy") and hasClickAction())
		saveScreen("discover-$device-moods")
		click(hasText("Cosy") and hasClickAction())
		await(hasContentDescription("Remove Cosy"))
		await(hasText("More to download", substring = true))
		await(hasContentDescription("Big Buck Bunny", substring = true))
		save("cosy")
		// Back lets the filter go before it leaves the page.
		back()
		awaitGone(hasContentDescription("Remove Cosy"))
		await(hasContentDescription("Coffee Run", substring = true))
	}

	@Test
	fun whereIsMyDownloadAndWhatStaysWhenSeerrIsAway() = with(drive) {
		show()
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		await(hasContentDescription("Getting 62 %", substring = true))
		save("landing")
		place("My requests")
		await(hasContentDescription("Getting 62 %", substring = true))
		await(hasContentDescription("Needs attention", substring = true))
		save("my-requests")

		app.fake.stand = { request -> if (request.host == "seerr.local") FakeReply(503, ByteArray(0), "text/plain") else null }
		pull()
		await(hasText("Seerr can't be reached.", substring = true))
		await(hasContentDescription("The Lantern Thief", substring = true))
		save("away")
	}

	@Test
	fun requestsWhoseTitlesDoNotLoadAreNotCalledNone() = with(drive) {
		app.fake.stand = { request ->
			val titles = request.path.startsWith("/api/v1/movie/") || request.path.startsWith("/api/v1/tv/")
			if (request.host == "seerr.local" && titles) FakeReply(503, ByteArray(0), "text/plain") else null
		}
		show()
		place("Discover")
		place("My requests")
		await(hasText("Seerr can't be reached"))
		app.fake.stand = null
		click(hasText("Try again") and hasClickAction())
		await(hasTestTag("request.movie/9103"))
	}

	@Test
	fun notInterestedCanBeTakenBack() = with(drive) {
		show()
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		val wing = poster("Wing It!")
		reveal(wing)
		hold(wing)
		click(hasText("Not interested") and hasClickAction())
		await(hasText("Undo"))
		awaitGone(wing)
		saveScreen("discover-$device-undo")
		click(hasText("Undo"))
		reveal(wing)
	}

	@Test
	fun nothingFoundSaysWhichFilterToLetGo() = with(drive) {
		show()
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		click(hasTestTag(FinderTags.Moods))
		click(hasText("Heists") and hasClickAction())
		await(poster("The Velvet Vault"))
		click(hasTestTag(FinderTags.Refine))
		pick("Genre", "Western")
		back()
		await(hasText("Without Western"))
		save("nothing")
		rule.onAllNodes(hasText("Clear all") and hasClickAction()).onLast().performClick()
		awaitGone(hasContentDescription("Remove Western"))
		await(hasTestTag("request.movie/9103"))
		click(hasTestTag(FinderTags.Moods))
		click(hasText("Heists") and hasClickAction())
		click(hasTestTag(FinderTags.Refine))
		pick("Genre", "Western")
		back()
		click(hasText("Without Western"))
		await(poster("The Velvet Vault"))
	}

	@Test
	fun searchFindsTheLibraryThenWhatCanBeDownloaded() = with(drive) {
		show()
		place("Movies")
		click(hasTestTag(FinderTags.Search))
		await(hasText("Movies") and isSelected())
		rule.onNode(hasSetTextAction()).performTextInput("Wing")
		await(hasText("More to download", substring = true))
		reveal(found("Wing It!"))
		save("search")
		// The page's own kind is only where it starts.
		rule.onNode(hasSetTextAction()).performTextReplacement("Caminandes")
		click(hasText("All") and hasClickAction())
		reveal(found("Caminandes"))
		reveal(found("Gran Dillama"))
	}

	/** A row of Refine, one of its choices, and back to the rows. */
	private fun AppDrive.pick(row: String, choice: String) {
		reveal(hasTestTag("refine.$row"))
		click(hasTestTag("refine.$row"))
		await(hasContentDescription("Back to Refine"))
		val option = hasText(choice) and hasClickAction()
		reveal(option)
		click(option)
		click(hasContentDescription("Back to Refine"))
		await(hasTestTag("refine.Years"))
	}

	private fun poster(title: String) = hasContentDescription(title, substring = true) and hasClickAction()

	private fun save(state: String) {
		app.art.awaitSettled(rule)
		rule.saveWindow("discover-$device-$state")
	}

	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(if (mode == ThemeMode.Dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, mode)
		rule.setContent {
			WholeWindow {
				MarqueeTheme(theme, container.typography) { MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = mode), onTheme = {}) }
			}
		}
	}

	companion object {
		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun devices() = listOf(Device.Tablet, Device.Phone)
	}
}
