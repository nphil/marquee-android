package com.nphil.marquee.ui.detail

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceDisplay
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.connectServices
import com.nphil.marquee.testing.disconnectServices
import com.nphil.marquee.testing.hasClickLabel
import com.nphil.marquee.testing.matchTheSeries
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.testing.WholeWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.discover.FinderTags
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
 * A title's page in every state it can be in, over the fake Plex, Seerr, Radarr, Sonarr, NZBGet and MDBList. The
 * pictures are `title-<device>-<state>.png`; the tablet's are dark, the phone's light.
 */
@RunWith(Parameterized::class)
class TitlePageTest(private val device: Device) {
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
	fun aDownloadShowsHowFarItIsAndWhereEveryStepStands() = with(drive) {
		show()
		request("movie/9103")
		await(hasTestTag(StatusTag) and hasStateDescription("62 percent"))
		await(hasText("62 %", substring = true) and hasText("min left", substring = true))
		save("downloading")
		click(hasTestTag(StatusTag))
		await(hasText("Live from NZBGet"))
		for (fact in listOf("Time left", "Speed", "Health")) await(hasText(fact))
		await(hasText("1080p", substring = true) and hasStateDescription("Done"))
		save("downloading-open")
	}

	@Test
	fun aCopyThatCannotBeAddedMakesWayForAnother() = with(drive) {
		show()
		request("movie/9151")
		await(hasTestTag(StatusTag) and hasText("Problem"))
		click(hasTestTag(StatusTag))
		await(hasText("Radarr says:", substring = true))
		save("problem")
		click(hasTestTag(AnotherCopyTag))
		await(hasTestTag(StatusTag) and hasText("Requested"))
		assertTrue("the copy was not dropped", app.fake.requestsTo("/api/v3/queue/2", "DELETE", "radarr.local").isNotEmpty())
	}

	@Test
	fun aFilmWithoutACopySaysWhatItWaitsFor() = with(drive) {
		show()
		request("movie/9152")
		await(hasTestTag(StatusTag) and hasText("Requested"))
		await(hasText("Waiting for a release"))
		click(hasTestTag(StatusTag))
		await(hasText("No copy exists yet. It downloads by itself when one does."))
		save("waiting")
		back()
		reveal(hasTestTag("request.movie/9153"))
		click(hasTestTag("request.movie/9153"))
		await(hasText("Looking for a copy"))
		click(hasTestTag(StatusTag))
		await(hasText("Last search"))
		save("searching")
	}

	@Test
	fun oneSeasonIsAskedForAndTheOthersStayOnOffer() = with(drive) {
		show()
		find("Northbound")
		await(hasText("All seasons · 22 episodes"))
		click(hasTestTag("title.season.1"))
		await(hasText("Season 1 · 8 episodes"))
		save("seasons")
		click(hasText("Download") and hasClickAction())
		await(hasTestTag(StatusTag) and hasText("Requested"))
		reveal(hasText("More to download"))
		await(hasTestTag("title.season.2"))
		rule.onNodeWithTag("title.season.1").assertIsNotEnabled()
		rule.onNodeWithTag("title.season.2").assertIsEnabled()
		save("seasons-more")
	}

	@Test
	fun aFilmToDownloadLeadsToItsThemesItsPeopleAndItsRequest() = with(drive) {
		show()
		find("Wing It!")
		await(hasText("Download") and hasClickAction())
		save("to-download")
		reveal(hasClickLabel("Open Milo Vale's page"))
		click(hasClickLabel("Open Milo Vale's page"))
		await(hasText("Milo Vale") and heading)
		back()
		reveal(hasText("Space") and hasClickAction())
		save("to-download-lower")
		click(hasText("Space") and hasClickAction())
		await(hasText("Space") and heading)
		reveal(hasContentDescription("Signal from Ceres", substring = true))
		back()
		reveal(hasText("Download") and hasClickAction())
		click(hasText("Download") and hasClickAction())
		await(hasTestTag(StatusTag) and hasText("Requested"))
	}

	@Test
	fun aPageSeerrDoesNotAnswerForCanBeAskedAgain() = with(drive) {
		show()
		await(hasText("Continue Watching"))
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		app.fake.stand = { request -> if (request.host == "seerr.local") FakeReply(503, ByteArray(0), "text/plain") else null }
		click(hasTestTag("request.movie/9103"))
		await(hasText("Try Again"))
		save("away")
		app.fake.stand = { null }
		click(hasText("Try Again"))
		await(hasTestTag(StatusTag) and hasText("Downloading"))
	}

	@Test
	fun aLibraryFilmKeepsWhatItsPageOffers() = with(drive) {
		show()
		place("Movies")
		click(hasContentDescription("Big Buck Bunny", substring = true) and hasClickAction())
		await(hasText("Play") and hasClickAction())
		await(hasContentDescription("Mark watched") or hasContentDescription("Mark unwatched"))
		await(hasContentDescription("Add to Watchlist") or hasContentDescription("Remove from Watchlist"))
		await(hasText("Critics", substring = true))
		save("library-film")
		click(hasContentDescription("More"))
		await(hasText("Share"))
		saveScreen("title-$device-library-more")
	}

	@Test
	fun aLibrarySeriesOffersTheSeasonsItLacks() = with(drive) {
		app.matchTheSeries()
		show()
		place("TV Shows")
		click(hasContentDescription("Caminandes", substring = true) and hasClickAction())
		await((hasText("Play") or hasText("Resume")) and hasClickAction())
		save("library-series")
		reveal(hasText("More to download"))
		await(hasTestTag("title.season.2"))
		save("library-series-more")
	}

	private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

	private fun AppDrive.request(id: String) {
		place("My requests")
		reveal(hasTestTag("request.$id"))
		click(hasTestTag("request.$id"))
	}

	/** Opens a title the libraries do not have, from Discover's own search. */
	private fun AppDrive.find(name: String) {
		place("Discover")
		await(hasTestTag("request.movie/9103"))
		click(hasTestTag(FinderTags.Search))
		await(hasSetTextAction())
		rule.onNode(hasSetTextAction()).performTextInput(name)
		click(hasContentDescription(name, substring = true) and hasClickAction())
	}

	private fun save(state: String) {
		app.art.awaitSettled(rule)
		rule.saveWindow("title-$device-$state")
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
