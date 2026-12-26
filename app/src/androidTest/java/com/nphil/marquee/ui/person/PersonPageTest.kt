package com.nphil.marquee.ui.person

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nphil.marquee.core.MRayLink
import com.nphil.marquee.core.PersonSubject
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.PlexRole
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.FakePerformers
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.ui.AppNavigation
import com.nphil.marquee.ui.components.ProvidePlexImages
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeMode
import com.nphil.marquee.ui.theme.lucent
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The performer page over the fake server, Requests and photo service, with made-up people. */
@RunWith(AndroidJUnit4::class)
class PersonPageTest {
	@get:Rule(order = 0)
	val app = SignedInToFake()

	@get:Rule(order = 1)
	val rule = createAndroidComposeRule<ComponentActivity>()

	private lateinit var people: FakePerformers

	@Before
	fun standIn() {
		people = FakePerformers(app.fake)
		app.fake.stand = people::answer
		runBlocking {
			app.container.seerr.save("http://seerr.local:5055", "k".repeat(40))
			app.container.seerr.setOn(true)
			app.container.seerr.setVerified(true)
			app.container.mray.save(MRayLink("http://mray.local:8080", "fake-mray-token"))
			app.container.mray.turnOn()
		}
	}

	@After
	fun forget() = runBlocking {
		app.container.mray.save(null)
		app.container.seerr.setOn(false)
	}

	@Test
	fun theBiographyFoldsAndTheGalleryLeavesThePageWhereItWas() {
		show(View(DpSize(411.dp, 891.dp), ada))
		await(hasContentDescription("23 photos of Ada North"))
		val before = bounds("person_biography").height
		tap("person_biography")
		rule.waitForIdle()
		assertTrue(bounds("person_biography").height > before * 2)
		back()
		rule.waitForIdle()
		assertEquals(before, bounds("person_biography").height)

		rule.onNode(hasTestTag("person_page")).performTouchInput { swipeUp(startY = centerY, endY = centerY - 200f) }
		rule.waitForIdle()
		val place = bounds("person_portrait")
		tap("person_portrait")
		await(hasContentDescription("Photo 1 of 23", substring = true))
		rule.onNode(hasTestTag("person_gallery")).performTouchInput { swipeLeft() }
		await(hasContentDescription("Photo 2 of 23", substring = true))
		back()
		gone(hasTestTag("person_gallery"))
		assertEquals(place, bounds("person_portrait"))

		// A swipe down does the same as Back.
		tap("person_portrait")
		await(hasTestTag("person_gallery"))
		rule.onNode(hasTestTag("person_gallery")).performTouchInput { swipeDown() }
		gone(hasTestTag("person_gallery"))
		assertEquals(place, bounds("person_portrait"))
	}

	@Test
	fun withMRayOffThePhotoServiceIsNotAskedAndThePortraitOpensAlone() {
		runBlocking { app.container.mray.turnOff() }
		show(View(DpSize(1280.dp, 800.dp), ada))
		await(hasText("Other titles", substring = true))
		assertEquals(emptyList<String>(), people.photoRequests())
		tap("person_portrait")
		await(hasTestTag("person_full"))
		back()
		gone(hasTestTag("person_full"))
	}

	/** The pictures a person compares with the design; each waits for what it shows. */
	@Test
	fun review() {
		var view by mutableStateOf<View?>(null)
		rule.setContent { view?.let { key(it) { Window(it) } } }
		fun page(name: String, next: View, count: Int) {
			view = next
			await(hasContentDescription(if (count > 1) "$count photos of ${next.subject.name}" else "Photo of ${next.subject.name}"))
			await(hasText("Other titles", substring = true))
			settle("person-$name")
		}
		for ((device, size) in Sizes) {
			page("$device-dawn", View(size, ada, dark = false), 23)
			page(device, View(size, ada), 23)
			tap("person_biography")
			settle("person-$device-open")
			rule.onNode(hasTestTag("person_page")).performTouchInput { swipeUp(startY = height * 0.8f, endY = height * 0.35f, durationMillis = 800) }
			settle("person-$device-scrolled")
			back()
			rule.waitForIdle()

			// The portrait on its way, a few frames apart.
			rule.mainClock.autoAdvance = false
			tap("person_portrait")
			for (at in listOf(64, 128, 224)) {
				rule.mainClock.advanceTimeBy(if (at == 64) 64L else if (at == 128) 64L else 96L)
				rule.saveWindow("person-$device-opening-$at")
			}
			rule.mainClock.autoAdvance = true
			await(hasTestTag("person_gallery"))
			settle("person-$device-gallery-1")
			repeat(2) {
				rule.onNode(hasTestTag("person_gallery")).performTouchInput { swipeLeft() }
				rule.waitForIdle()
			}
			settle("person-$device-gallery-3")
			rule.onNode(hasTestTag("person_gallery")).performTouchInput { click(center) }
			await(hasTestTag("person_full"))
			settle("person-$device-full")
			back()
			await(hasTestTag("person_gallery"))
			back()
			gone(hasTestTag("person_gallery"))

			page("$device-two", View(size, ben), 2)
			tap("person_portrait")
			await(hasTestTag("person_gallery"))
			settle("person-$device-two-gallery")
			page("$device-one", View(size, cleo), 1)
			tap("person_portrait")
			await(hasTestTag("person_full"))
			settle("person-$device-one-full")
			page("$device-large", View(size, ada, font = 2f), 23)
			tap("person_portrait")
			await(hasTestTag("person_gallery"))
			settle("person-$device-large-gallery")
		}
	}

	private val ada = PersonSubject.of(PlexRole(id = FakePerformers.ADA_ON_SERVER, name = "Ada North"), PlexItem(ratingKey = "105")).copy(tmdbId = 1)
	private val ben = ada.copy(name = "Ben Okoro", tmdbId = 2)
	private val cleo = ada.copy(name = "Cleo Marsh", tmdbId = 3)

	private data class View(val size: DpSize, val subject: PersonSubject, val dark: Boolean = true, val font: Float = 1f)

	private fun show(view: View) = rule.setContent { Window(view) }

	@Composable
	private fun Window(view: View) {
		val container = app.container
		val theme = container.themes.resolve(if (view.dark) LucentTheme.DEFAULT_DARK else LucentTheme.DEFAULT_LIGHT, if (view.dark) ThemeMode.Dark else ThemeMode.Light)
		DeviceWindow(view.size) {
			val density = LocalDensity.current.density
			val sidewaysPhone = view.size.height < 600.dp
			val inset = { dp: Int -> (dp * density).toInt() }
			val insets = WindowInsetsCompat.Builder()
				.setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, inset(if (sidewaysPhone) 24 else 32), 0, 0))
				.setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, inset(20)))
				.setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(if (sidewaysPhone) inset(40) else 0, 0, 0, 0))
				.build()
			DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(view.font) then DeviceConfigurationOverride.WindowInsets(insets)) {
				MarqueeTheme(theme, container.typography) {
					Box(Modifier.fillMaxSize().background(lucent.canvas)) {
						ProvidePlexImages(container) {
							AppNavigation(container) { navigator -> LaunchedEffect(Unit) { navigator.openPerson(view.subject) } }
						}
					}
				}
			}
		}
	}

	private fun settle(name: String) {
		app.art.awaitSettled(rule)
		rule.saveWindow(name)
	}

	private fun tap(tag: String) = rule.onAllNodes(hasTestTag(tag)).onFirst().performTouchInput { click(Offset(width * 0.4f, height * 0.3f)) }

	private fun bounds(tag: String) = rule.onAllNodes(hasTestTag(tag)).onFirst().fetchSemanticsNode().boundsInRoot

	private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

	private fun gone(what: SemanticsMatcher) = rule.waitUntilDoesNotExist(what, LoadMillis)

	private fun await(what: SemanticsMatcher) {
		try {
			rule.waitUntilAtLeastOneExists(what, LoadMillis)
		} catch (e: Throwable) {
			throw AssertionError("The screen:\n${rule.onAllNodes(isRoot()).printToString()}\nAsked for:\n${app.fake.requests.joinToString("\n") { it.substringBefore('?') }}", e)
		}
	}

	private companion object {
		const val LoadMillis = 30_000L
		val Sizes = listOf(
			"tablet" to Device.Tablet.size, "tablet-portrait" to Device.TabletPortrait.size, "phone" to Device.Phone.size, "phone-sideways" to DpSize(891.dp, 411.dp),
		)
	}
}
