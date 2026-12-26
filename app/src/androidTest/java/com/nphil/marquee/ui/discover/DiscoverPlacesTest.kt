package com.nphil.marquee.ui.discover

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.NzbGetLink
import com.nphil.marquee.core.TabLayout
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceDisplay
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.connectSeerr
import com.nphil.marquee.testing.disconnectServices
import com.nphil.marquee.testing.hasClickLabel
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.testing.WholeWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Every place is one or two taps away, with the services of Discover set up and without them. */
@RunWith(Parameterized::class)
class DiscoverPlacesTest(private val device: Device) {
	@get:Rule(order = 0)
	val display = DeviceDisplay(device)

	@get:Rule(order = 1)
	val app = SignedInToFake()

	@get:Rule(order = 2)
	val rule = createComposeRule()

	private val drive by lazy { AppDrive(rule, device) }

	@Before
	fun setUp() {
		app.disconnectServices()
		app.prefer {
			setTabLayout(TabLayout.standard)
			setSidebarExpanded(false)
		}
	}

	@After
	fun tearDown() = app.disconnectServices()

	@Test
	fun everyPlaceOpens() = with(drive) {
		app.connectSeerr()
		val libraries = InstrumentationRegistry.getInstrumentation().context.assets.open("pms/library/moreSections.json").use { it.readBytes() }
		app.fake.stand = { request -> if (request.path == "/library/sections") FakeReply(200, libraries, "application/json") else null }
		show()
		await(hasText("Continue Watching"))
		for ((place, shows) in places) {
			place(place)
			await(shows)
		}
		// What the Library tab held is under Movies and TV Shows.
		place("Movies")
		click(hasText("Recommended") and hasClickAction())
		await(hasText("Top Rated"))
		click(hasText("Collections") and hasClickAction())
		await(hasContentDescription("Blender Open Movies", substring = true) or hasText("Blender Open Movies"))
		click(hasText("All") and hasClickAction())
		for (library in listOf("Family Films", "Movies")) {
			click(hasClickLabel("Choose library"))
			click(hasText(library) and hasClickAction() and !hasClickLabel("Choose library") and !tab)
			await(hasText(library) and hasClickLabel("Choose library"))
		}
		place("Home")
		if (device == Device.Phone) {
			click(hasContentDescription("Your places and Settings"))
			click(hasText("Edit Home") and hasClickAction())
		} else {
			click(hasContentDescription("Edit Home"))
		}
		await(hasText("Home Rows"))
		click(hasText("Done") and hasClickAction())
		if (device == Device.Phone) {
			place("Home")
			click(hasContentDescription("Your places and Settings"))
			await(hasText("My requests"))
			saveScreen("discover-$device-profile-menu")
			back()
		}
		settings()
		await(hasText("Account"))
	}

	/** Discover offers to connect Seerr, and no page asks a service that is off, though its address is known. */
	@Test
	fun nothingIsAskedOfAServiceThatIsOff() = with(drive) {
		runBlocking {
			app.container.seerr.save("http://seerr.local:5055", "k".repeat(40))
			app.container.nzbget.save(NzbGetLink("http://nzbget.local:6789", "viewer", "fakefakefake"))
			app.container.mdblist.save("f".repeat(32))
		}
		show()
		place("Discover")
		await(hasText("Connect Seerr"))
		rule.saveWindow("discover-$device-not-set-up")
		place("Movies")
		click(hasTestTag(FinderTags.Moods))
		click(hasText("Capers") and hasClickAction())
		await(hasContentDescription("Remove Capers"))
		click(hasContentDescription("Big Buck Bunny", substring = true) and hasClickAction())
		await(hasText("Big Buck Bunny"))
		rule.waitForIdle()
		for (host in services) assertEquals(host, emptyList<String>(), app.fake.requests.filter { host in it })
	}

	@Test
	fun theServicePagesSayWhetherTheConnectionWorks() = with(drive) {
		runBlocking {
			app.container.nzbget.save(NzbGetLink("http://nzbget.local:6789", "viewer", "fakefakefake"))
			app.container.mdblist.save("f".repeat(32))
		}
		show()
		settingsPage("NZBGet")
		// Off until its switch is turned on; only then is there something to say.
		await(hasText("https://nzbget.local") or hasText("http://nzbget.local:6789"))
		assertEquals(emptyList<String>(), app.fake.requests.filter { "nzbget" in it })
		click(hasText("NZBGet") and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
		await(hasText("Connected · NZBGet 24.5"))
		rule.saveWindow("settings-$device-nzbget")
		if (device == Device.Phone) back()
		reveal(hasText("MDBList") and hasClickAction())
		click(hasText("MDBList") and hasClickAction())
		click(hasText("MDBList") and SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
		await(hasText("Connected as viewer · 14 of 1000 calls used today"))
		rule.saveWindow("settings-$device-mdblist")
	}

	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(LucentTheme.DEFAULT_DARK, ThemeMode.Dark)
		rule.setContent {
			WholeWindow {
				MarqueeTheme(theme, container.typography) {
					MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = ThemeMode.Dark), onTheme = {})
				}
			}
		}
	}

	companion object {
		private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
		private val services = listOf("seerr", "radarr", "sonarr", "nzbget", "mdblist")

		private val places = listOf(
			"Movies" to hasContentDescription("Big Buck Bunny", substring = true),
			"TV Shows" to hasContentDescription("Caminandes", substring = true),
			"Discover" to hasText("Trending"),
			"Live TV" to (hasText("Live TV") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)),
			"Watchlist" to hasContentDescription("Wing It!", substring = true),
			"Saved" to hasText("Nothing saved yet"),
			"My requests" to hasContentDescription("The Lantern Thief", substring = true),
		)

		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun devices() = listOf(Device.Tablet, Device.Phone)
	}
}
