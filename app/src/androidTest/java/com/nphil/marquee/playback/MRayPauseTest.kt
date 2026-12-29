package com.nphil.marquee.playback

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.DpSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.MRayLink
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.fakeplex.router.FakeRequest
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.FakePerformers
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.deviceWindow
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.testing.shell
import com.nphil.marquee.ui.AppNavigation
import com.nphil.marquee.ui.components.ProvidePlexImages
import com.nphil.marquee.ui.settings.MRayPage
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeMode
import com.nphil.marquee.ui.theme.lucent
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * M-Ray on the paused player, end to end on the emulator: the real [AppNavigation] and player, Core's M-Ray client and
 * its placement of the names, and an M-Ray server that answers with made-up people. The film is silence, so the names
 * stand on black.
 */
@RunWith(AndroidJUnit4::class)
class MRayPauseTest {
	@get:Rule(order = 0)
	val app = SignedInToFake(film = silence(seconds = 300))

	@get:Rule(order = 1)
	val rule = createAndroidComposeRule<ComponentActivity>()

	@Volatile
	private var broken = false

	@Volatile
	private var finding = false
	private val people by lazy { FakePerformers(app.fake) }
	private val ada = hasContentDescription("Ada North, The Pilot")
	private val trivia = hasContentDescription("Trivia from Reddit: The storm was drawn in one night.")
	private val back = hasContentDescription("M-Ray") and hasClickAction()
	/** New numbers for each test: the app keeps the ones it has read. */
	private val firstFact = (System.nanoTime() % 1_000_000_000).toInt()

	@Before
	fun standIn() {
		app.fake.stand = { people.answer(it) ?: answer(it) }
		// The system's "Viewing full screen" bubble would cover the player in the screenshots.
		InstrumentationRegistry.getInstrumentation().uiAutomation
			.executeShellCommand("settings put secure immersive_mode_confirmations confirmed").close()
	}

	@After
	fun forget() = runBlocking { app.container.mray.save(null) }

	@Test
	fun offThePausedPlayerIsAsBeforeAndTheServerIsNotAsked() {
		runBlocking { app.container.mray.save(MRayLink(SERVER, "fake-mray-token")) }
		pauseTheFilm(Device.Tablet.size)
		// Past the second after which M-Ray would have come up.
		val end = System.currentTimeMillis() + 3_000
		rule.waitUntil(LoadMillis) { System.currentTimeMillis() > end }
		assertEquals(emptyList<String>(), asked())
		// The ways to the usual controls and back, which only M-Ray's screen needs.
		assertFalse(shows(hasContentDescription("Controls")))
		assertFalse(shows(back))
	}

	@Test
	fun onATabletANameOpensThePersonAndPlayIsOneTap() = names(Device.Tablet)

	@Test
	fun onAPhoneANameOpensThePersonAndPlayIsOneTap() = names(Device.Phone)

	private fun names(device: Device) {
		finding = true
		turnOn()
		pauseTheFilm(device.size)
		await("the note that M-Ray is looking") { shows(hasText("Finding", substring = true)) }
		assertFalse(shows(hasText("Cast")))
		rule.waitForIdle()
		val before = playBounds()
		rule.saveWindow("mray-finding-${device.file}")
		finding = false
		await("Ada's name") { shows(ada) }
		rule.waitForIdle()
		assertEquals("Play moved when the names came", before, playBounds())
		assertTrue(shows(trivia))
		rule.saveWindow("mray-ready-${device.file}")

		rule.onAllNodes(hasContentDescription("Controls")).onFirst().performClick()
		await("the usual controls") { shows(back) && !shows(ada) }
		rule.saveWindow("mray-behind-${device.file}")
		rule.onAllNodes(back).onFirst().performClick()
		await("the names again") { shows(ada) && shows(trivia) && !shows(back) }

		rule.onAllNodes(ada).onFirst().performClick()
		await("Ada's titles") { shows(hasContentDescription("Sprite Fright")) }
		rule.saveWindow("mray-person-${device.file}")

		// The performer's page opens over the paused film and goes back to the card.
		rule.onAllNodes(hasText("See all", substring = true) and hasClickAction()).onFirst().performClick()
		await("Ada's page") { shows(hasTestTag("person_page")) && shows(hasContentDescription("23 photos of Ada North")) }
		app.art.awaitSettled(rule)
		rule.saveWindow("mray-performer-${device.file}")
		rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
		await("the page gone") { !shows(hasTestTag("person_page")) }
		assertTrue(shows(hasContentDescription("Sprite Fright")))
		assertFalse(onMain { app.container.playback.session?.player?.isPlaying == true })
		// Back puts the card away and leaves the film paused.
		rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
		await("the card gone") { !shows(hasContentDescription("Sprite Fright")) }
		assertTrue(shows(ada))

		rule.onAllNodes(hasContentDescription("Play") and hasClickAction()).onFirst().performClick()
		await("the film playing with M-Ray gone") { !shows(ada) && onMain { app.container.playback.session?.player?.isPlaying == true } }
	}

	@Test
	fun onItsSideAPhoneOpensTheTriviaAndATapOnThePictureKeepsAWayBack() {
		turnOn()
		pauseTheFilm(SIDEWAYS)
		await("the trivia and the names") { shows(trivia) && shows(ada) }
		rule.saveWindow("mray-ready-phone-sideways")

		// The top of the picture, beside every name.
		touch(0.5f, 0.1f)
		await("the usual controls") { shows(back) && !shows(ada) }
		rule.saveWindow("mray-behind-phone-sideways")
		rule.onAllNodes(back).onFirst().performClick()
		await("the trivia and the names again") { shows(trivia) && shows(ada) }

		// Its button closes it, and it stays closed.
		rule.onAllNodes(hasContentDescription("Trivia")).onFirst().performClick()
		await("the trivia gone") { !shows(trivia) }
		assertTrue(shows(ada))
	}

	@Test
	fun aFactReadIsGoneAtTheNextPauseAndWithNoneLeftThereIsNoButton() {
		val second = hasContentDescription("Trivia from Wikipedia: The mill was built twice.")
		val third = hasContentDescription("Trivia: A line of the owner's.")
		turnOn()
		pauseTheFilm(SIDEWAYS)
		await("the first fact") { shows(trivia) && shows(ada) }
		rule.saveWindow("mray-trivia-first-phone-sideways")
		awaitReports(1)
		assertTrue("a read fact stays until the film plays", shows(trivia))

		playAndPause()
		await("the second fact") { shows(second) }
		assertFalse(shows(trivia))
		awaitReports(2)
		rule.onAllNodes(second).onFirst().performClick()
		await("the third fact") { shows(third) }
		awaitReports(3)

		playAndPause()
		await("the names") { shows(ada) }
		rule.waitForIdle()
		assertFalse(shows(hasContentDescription("Trivia", substring = true)))
		rule.saveWindow("mray-trivia-none-phone-sideways")
	}

	@Test
	fun atTheLargestTextTheTriviaWaitsForItsButton() {
		turnOn()
		pauseTheFilm(SIDEWAYS, fontScale = 2f)
		await("the names") { shows(ada) }
		rule.saveWindow("mray-ready-phone-sideways-largest")
		assertFalse(shows(trivia))
		rule.onAllNodes(hasContentDescription("Trivia")).onFirst().performClick()
		await("the trivia") { shows(trivia) }
	}

	@Test
	fun aServerThatFailsLeavesTheTitlesOwnCast() {
		broken = true
		turnOn()
		pauseTheFilm(Device.Tablet.size)
		await("the title's own cast") { shows(hasContentDescription("Ada North, Pilot in Plex")) }
		rule.saveWindow("mray-own-cast-tablet")
		assertTrue(shows(hasContentDescription("Play") and hasClickAction()))
	}

	@Test
	fun theSettingsPageShowsWhatTheServerSays() {
		turnOn()
		show(Device.Tablet.size) { MRayPage(PaddingValues()) }
		await("what the server said") { shows(hasText("40 of 900", substring = true)) }
		rule.saveWindow("mray-settings-tablet")
	}

	private fun playBounds() = rule.onAllNodes(hasContentDescription("Play") and hasClickAction()).onFirst().fetchSemanticsNode().boundsInRoot

	private fun playAndPause() {
		rule.onAllNodes(hasContentDescription("Play") and hasClickAction()).onFirst().performClick()
		await("the film playing with M-Ray gone") { !shows(ada) && onMain { app.container.playback.session?.player?.isPlaying == true } }
		onMain { app.container.playback.session?.player?.pause() }
	}

	/** The server is told of a fact once it was in view for three seconds. */
	private fun awaitReports(count: Int) = await("report $count of a read fact") { asked().count { "/v1/trivia/shown" in it } == count }

	/**
	 * A touch from the system, at a part of the window's width and height. The picture tells a tap from a hold by the
	 * system's clock, which a test's own touches do not follow.
	 */
	private fun touch(x: Float, y: Float) {
		val window = rule.deviceWindow().fetchSemanticsNode().boundsInWindow
		val origin = IntArray(2).also { rule.activity.window.decorView.getLocationOnScreen(it) }
		shell("input tap ${origin[0] + window.left + window.width * x} ${origin[1] + window.top + window.height * y}")
	}

	private fun turnOn() {
		runBlocking {
			app.container.mray.save(MRayLink(SERVER, "fake-mray-token"))
			app.container.mray.turnOn()
		}
	}

	private fun pauseTheFilm(size: DpSize, fontScale: Float = 1f) {
		show(size, fontScale) {
			AppNavigation(app.container) { navigator -> LaunchedEffect(Unit) { navigator.openPlayer(PlexItem(ratingKey = ELEPHANTS_DREAM), fromStart = true) } }
		}
		await("the film playing") { onMain { app.container.playback.session?.player?.isPlaying == true } }
		onMain { app.container.playback.session?.player?.pause() }
	}

	/** What the app asked the M-Ray server for. */
	private fun asked() = app.fake.requests.filter { "//mray.local" in it }

	private fun shows(what: SemanticsMatcher) = rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

	private fun <T> onMain(read: () -> T): T {
		var value: Result<T>? = null
		InstrumentationRegistry.getInstrumentation().runOnMainSync { value = runCatching(read) }
		return value!!.getOrThrow()
	}

	/** Fails with the screen and the paths the app asked for, never their queries: those carry tokens. */
	private fun await(what: String, condition: () -> Boolean) {
		try {
			rule.waitUntil(LoadMillis, condition)
		} catch (e: Throwable) {
			val asked = app.fake.requests.joinToString("\n") { it.substringBefore('?') }
			throw AssertionError("no $what within $LoadMillis ms.\nThe app asked for:\n$asked\nThe screen:\n${rule.onRoot().printToString()}", e)
		}
	}

	private fun show(size: DpSize, fontScale: Float = 1f, content: @Composable () -> Unit) {
		val container = app.container
		val theme = container.themes.resolve(LucentTheme.DEFAULT_DARK, ThemeMode.Dark)
		rule.setContent {
			// The app's own client cannot reach the fake server; the fake's can.
			CompositionLocalProvider(LocalPlaybackHttp provides app.fake.client) {
				DeviceWindow(size) {
					DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
						MarqueeTheme(theme, container.typography) {
							ProvidePlexImages(container) { Box(Modifier.fillMaxSize().background(lucent.canvas)) { content() } }
						}
					}
				}
			}
		}
	}

	private fun answer(request: FakeRequest): FakeReply? = when {
		request.host == "mray.local" -> when {
			request.header("Authorization") != "Bearer fake-mray-token" -> json("""{"error":"token"}""", 401)
			request.path == "/v1/scene" -> when {
				broken -> json("{}", 500)
				finding -> json("""{"status":"loading"}""")
				else -> json(SCENE)
			}
			request.path == "/v1/prepare" || request.path == "/v1/trivia/shown" -> json("{}")
			request.path == "/v1/trivia" -> json(facts())
			else -> json(STATUS)
		}
		// The fixture's film has no cast.
		request.path == "/library/metadata/$ELEPHANTS_DREAM" && request.method == "GET" -> json(withCast(request))
		else -> null
	}

	private fun withCast(request: FakeRequest): String =
		app.fake.router.answer(request)!!.body.decodeToString().replaceFirst("\"ratingKey\"", "$ROLES,\"ratingKey\"")

	private fun json(body: String, status: Int = 200) = FakeReply(status, body.toByteArray(), "application/json")

	/** Three facts to read and one that another screen showed lately. */
	private fun facts() = """{"status":"ready","trivia":[
		{"id":$firstFact,"text":"The storm was drawn in one night.","source":"reddit","url":"https://www.reddit.com/r/storms","fresh":true},
		{"id":${firstFact + 1},"text":"The mill was built twice.","source":"wikipedia","url":"","fresh":true},
		{"id":${firstFact + 2},"text":"A line of the owner's.","source":"mine","url":"","fresh":true},
		{"id":${firstFact + 3},"text":"Shown elsewhere lately.","source":"fandom","url":"","fresh":false}]}"""

	private companion object {
		/** Long enough for the emulator's first frames, the fixtures' answers and the audio's start. */
		const val LoadMillis = 40_000L
		val SIDEWAYS = DpSize(Device.Phone.size.height, Device.Phone.size.width)
		const val ELEPHANTS_DREAM = "105"
		const val SERVER = "http://mray.local:8080"

		const val ROLES =
			"\"Role\":[{\"id\":900,\"tag\":\"Ada North\",\"role\":\"Pilot in Plex\",\"thumb\":\"/art/ada.jpg\"},{\"id\":901,\"tag\":\"Ben Okoro\",\"role\":\"Navigator\",\"thumb\":\"/art/ben.jpg\"}]"
		const val STATUS =
			"""{"ok":true,"version":"1.0","enabled":true,"amazon":{"configured":true,"enabled":true,"used":40,"limit":900,"stopped":false}}"""
		const val SCENE =
			"""{"status":"ready","frame":{"position_ms":1000,"width":1920,"height":1080},
			"faces":[
			{"tmdb_person_id":1,"name":"Ada North","character":"The Pilot","headshot_url":"https://image.tmdb.org/t/p/h632/a.jpg","confidence":0.99,"box":{"x":0.15,"y":0.15,"w":0.1,"h":0.24},"voice":false},
			{"tmdb_person_id":2,"name":"Ben Okoro","character":"The Navigator","headshot_url":"https://image.tmdb.org/t/p/h632/b.jpg","confidence":0.97,"box":{"x":0.7,"y":0.3,"w":0.1,"h":0.24},"voice":false}],
			"cast":[{"tmdb_person_id":3,"name":"Cleo Marsh","character":"The Mechanic","headshot_url":"https://image.tmdb.org/t/p/h632/c.jpg","order":2,"voice":false}],
			"trivia":[{"text":"The storm was drawn in one night.","source":"reddit","url":"https://www.reddit.com/r/storms"},{"text":"A line of the owner's.","source":"mine","url":""}]}"""

		/** Silence as an 8 kHz mono 16-bit PCM WAV, which Media3 plays without a video decoder. */
		fun silence(seconds: Int): ByteArray {
			val rate = 8_000
			val data = rate * 2 * seconds
			return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
				put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
				put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
				put("data".toByteArray()).putInt(data)
			}.array()
		}
	}
}
