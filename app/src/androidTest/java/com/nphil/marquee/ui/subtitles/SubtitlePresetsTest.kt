package com.nphil.marquee.ui.subtitles

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.QualityPreset
import com.nphil.marquee.data.SubtitleColour
import com.nphil.marquee.core.SubtitleStyleAction
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.fakeplex.router.FakeRequest
import com.nphil.marquee.playback.LocalPlaybackHttp
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceDisplay
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.WholeWindow
import com.nphil.marquee.testing.saveScreenshot
import com.nphil.marquee.ui.AppNavigation
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.components.ProvidePlexImages
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Named subtitle presets, in Settings and over a paused film, with a picture of every state in each window. */
@RunWith(Parameterized::class)
class SubtitlePresetsTest(private val look: Look) {
	@get:Rule(order = 0)
	val display = DeviceDisplay(look.device, look.fontScale, look.turned)

	@get:Rule(order = 1)
	val app = SignedInToFake(film = InstrumentationRegistry.getInstrumentation().context.assets.open("trailers/scope.mp4").use { it.readBytes() })

	@get:Rule(order = 2)
	val rule = createAndroidComposeRule<ComponentActivity>()

	// A phone on its side is as wide as a tablet, and gets a tablet's sidebar.
	private val drive by lazy { AppDrive(rule, if (look.turned) Device.Tablet else look.device) }
	private val styles get() = app.container.subtitleStyles
	private val profile get() = checkNotNull(app.container.session.state.value.user).uuid

	@Before
	fun setUp() {
		app.fake.stand = ::answer
		app.prefer { setSidebarExpanded(false) }
	}

	@After
	fun forgetPresets() = runBlocking {
		styles.restore(profile, "")
		styles.act(profile, SubtitleStyleAction.BuiltIn, "blend")
		play(QualityPreset.AUTO)
	}

	@Test
	fun aPresetIsSavedChangedRenamedDeletedAndBroughtBack() = with(drive) {
		savePresets("Anime", "Night")
		openSettings()
		picture("subtitle-presets-$look")

		tapTile(builtIn("netflix"))
		await(builtIn("netflix") and isSelected())
		awaitGone(hasTestTag("style.save"))
		tapRow("Bold")
		await(hasTestTag("style.save"))
		picture("subtitle-presets-offer-$look")

		click(hasTestTag("style.save"))
		await(hasTestTag("style.name.save") and isEnabled())
		picture("subtitle-presets-name-$look")
		type("Night")
		await(hasTestTag("style.name.save") and hasText("Replace"))
		picture("subtitle-presets-taken-$look")
		type("Evening")
		await(hasTestTag("style.name.save") and hasText("Save") and isEnabled())
		click(hasTestTag("style.name.save"))
		awaitGone(hasTestTag("style.save"))
		assertEquals(listOf("Evening", "Night", "Anime"), names())
		await(tile("Evening") and isSelected())
		picture("subtitle-presets-saved-$look")

		tapRow("Bold")
		await(hasTestTag("style.update"))
		showPresets()
		await(tile("Evening") and hasStateDescription("Changed"))
		picture("subtitle-presets-changed-$look")
		click(hasTestTag("style.update"))
		await(hasText("Updated “Evening”"))
		awaitGone(hasStateDescription("Changed"))

		click(hasContentDescription("Options for Evening"))
		click(hasText("Rename"))
		type("Late")
		await(hasTestTag("style.name.save") and isEnabled())
		click(hasTestTag("style.name.save"))
		await(tile("Late"))

		hold(tile("Late"))
		await(hasText("Delete"))
		picture("subtitle-presets-actions-$look")
		click(hasText("Delete"))
		awaitGone(tile("Late"))
		assertEquals(listOf("Night", "Anime"), names())
		picture("subtitle-presets-deleted-$look")
		click(hasText("Undo"))
		await(tile("Late"))
		assertEquals(listOf("Late", "Night", "Anime"), names())
		assertEquals("another profile has them too", emptyList<String>(), names("someone-else"))
	}

	@Test
	fun aFullListOffersToReplaceOne() = with(drive) {
		savePresets("Travel", "Sunday", "Kids", "Bedroom", "Foreign Films", "Cinema", "Documentaries", "Loud Room", "Anime", "Night")
		openSettings()
		tapRow("Bold")
		click(hasTestTag("style.saveNew"))
		await(hasText("Replace"))
		type("Evening")
		rule.onNode(hasTestTag("style.name")).performImeAction()
		picture("subtitle-presets-full-$look")
		val anime = hasText("Anime") and hasClickAction() and !hasTestTag("style.saved")
		rule.onNode(anime).performScrollTo()
		click(anime)
		await(hasTestTag("style.name.save") and hasText("Replace") and isEnabled())
		click(hasTestTag("style.name.save"))
		await(hasText("Replaced “Anime”"))
		rule.waitUntil(LoadMillis) { "Evening" in names() }
		assertEquals(10, names().size)
		assertEquals(false, "Anime" in names())
	}

	@Test
	fun theFilmIsThePreviewInThePlayer() = with(drive) {
		savePresets("Anime", "Night")
		// Automatic would ask the fake server for a lower quality, which it cannot make.
		play(QualityPreset.ORIGINAL)
		show { AppNavigation(app.container) { navigator -> LaunchedEffect(Unit) { navigator.openPlayer(PlexItem(ratingKey = FILM), fromStart = true) } } }
		rule.waitUntil(LoadMillis) { onMain { app.container.playback.session?.player?.isPlaying == true } }
		onMain { app.container.playback.session?.player?.pause() }
		click(hasContentDescription("Subtitles") and hasClickAction())
		click(hasText("Subtitle Style") and hasClickAction())
		await(tile("Night"))
		picture("subtitle-player-$look")
		tapTile(tile("Anime"))
		await(tile("Anime") and isSelected())
		tapRow("Bold")
		await(hasTestTag("style.update"))
		picture("subtitle-player-changed-$look")
		click(hasTestTag("style.saveNew"))
		type("Evening")
		await(hasTestTag("style.name.save") and isEnabled())
		picture("subtitle-player-name-$look")
		click(hasTestTag("style.name.save"))
		awaitGone(hasTestTag("style.update"))
		assertEquals(listOf("Evening", "Night", "Anime"), names())
	}

	/** The presets in turn, each a built-in look with a colour of its own; the last is the first in the list and the one in use. */
	private fun savePresets(vararg names: String) = runBlocking {
		val builtIns = styles.builtIns()
		names.forEachIndexed { index, name ->
			styles.act(profile, SubtitleStyleAction.BuiltIn, builtIns[(index + 1) % builtIns.size].id)
			styles.change(profile) { it.copy(colour = if (index % 2 == 0) SubtitleColour.Yellow else SubtitleColour.Cyan) }
			assertEquals(null, styles.act(profile, SubtitleStyleAction.Save, name = name))
		}
	}

	private fun play(quality: Int) {
		runBlocking { app.container.settings.updatePlayback(profile) { it.copy(quality = quality) } }
	}

	private fun names(of: String = profile) = runBlocking { styles.style(of).first() }.presets.map { it.name }

	private fun tile(name: String) = hasContentDescription(name) and hasTestTagInside("style.saved")

	private fun builtIn(id: String) = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasTestTagInside("style.preset.$id")

	/** A tile's picture carries its name and says whether it is chosen; the tag is on the tile. */
	private fun hasTestTagInside(tag: String) = SemanticsMatcher("inside $tag") { node ->
		generateSequence(node) { it.parent }.any { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
	}

	private fun AppDrive.tapTile(tile: SemanticsMatcher) {
		showPresets()
		reveal(tile, SemanticsMatcher("in a shelf") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("style.shelf.") == true })
		click(tile)
	}

	private fun showPresets() {
		rule.onNode(hasTestTag("style.list")).performScrollToIndex(0)
	}

	/** The whole screen: over the player the system's bars are away, and the panel reaches further than the window did. */
	private fun picture(name: String) {
		rule.waitForIdle()
		Thread.sleep(SettleMillis)
		InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().saveScreenshot(name)
	}

	private fun AppDrive.tapRow(label: String) {
		val row = hasText(label) and hasClickAction()
		reveal(row, hasTestTag("style.list"))
		click(row)
	}

	private fun type(name: String) {
		drive.await(hasTestTag("style.name"))
		rule.onNode(hasTestTag("style.name")).performTextReplacement(name)
	}

	private fun AppDrive.openSettings() {
		show { MarqueeApp(app.container, look.choice, onTheme = {}) }
		settingsPage("Subtitle Style")
		await(hasTestTag("style.preset.blend"))
	}

	private fun show(content: @Composable () -> Unit) {
		val container = app.container
		val theme = container.themes.resolve(if (look.mode == ThemeMode.Dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, look.mode)
		rule.setContent {
			// The app's own client cannot reach the fake server; the fake's can.
			CompositionLocalProvider(LocalPlaybackHttp provides app.fake.client) {
				WholeWindow { MarqueeTheme(theme, container.typography) { ProvidePlexImages(container) { content() } } }
			}
		}
	}

	private fun <T> onMain(read: () -> T): T {
		var value: Result<T>? = null
		InstrumentationRegistry.getInstrumentation().runOnMainSync { value = runCatching(read) }
		return value!!.getOrThrow()
	}

	/** The fixture's film has no subtitles. */
	private fun answer(request: FakeRequest): FakeReply? = when (request.path) {
		"/library/metadata/$FILM" if request.method == "GET" -> {
			val film = app.fake.router.answer(request)!!.body.decodeToString()
			FakeReply(200, film.replaceFirst(Regex("\"Stream\"\\s*:\\s*\\["), "\$0" + SUBTITLES.replace("\$", "") + ",").toByteArray(), "application/json")
		}
		"/library/streams/10513" -> FakeReply(200, LINES.toByteArray(), "application/x-subrip")
		else -> null
	}

	enum class Look(
		private val file: String, val device: Device, val mode: ThemeMode, val fontScale: Float = 1f, val turned: Boolean = false,
	) {
		Phone("phone", Device.Phone, ThemeMode.Dark),
		PhoneTurned("phone-turned", Device.Phone, ThemeMode.Dark, turned = true),
		PhoneLarge("phone-large-dawn", Device.Phone, ThemeMode.Light, fontScale = 2f),
		Tablet("tablet-dawn", Device.Tablet, ThemeMode.Light),
		TabletPortrait("tablet-portrait", Device.TabletPortrait, ThemeMode.Dark),
		;

		val choice get() = ThemeChoice(matchSystem = false, fixedMode = mode)

		override fun toString() = file
	}

	companion object {
		/** Long enough for the emulator's first frames, the fixtures' answers and the film's start. */
		private const val LoadMillis = 40_000L

		/** A window's own opening animation runs on the system's clock. */
		private const val SettleMillis = 600L
		private const val FILM = "105"
		private const val SUBTITLES =
			"""{"id":10513,"streamType":3,"codec":"srt","key":"/library/streams/10513","selected":true,"language":"English","languageCode":"eng","displayTitle":"English (SRT External)","extendedDisplayTitle":"English (SRT External)"}"""
		private const val LINES = "1\n00:00:00,000 --> 00:01:25,000\nAt the left you can see the wires.\nOn the right, <i>nothing at all</i>.\n"

		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun looks(): List<Look> = Look.entries
	}
}
