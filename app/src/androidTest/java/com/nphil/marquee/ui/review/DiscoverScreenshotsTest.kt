package com.nphil.marquee.ui.review

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.saveScreenshot
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.library.LibraryTags
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/** Discover and the profile picker in a phone window, over the fake Plex and Seerr of core/UITests/FakePlex. */
class DiscoverScreenshotsTest {
	@get:Rule(order = 0)
	val app = SignedInToFake()

	@get:Rule(order = 1)
	val rule = createComposeRule()

	@Test
	fun discoverItsViewSheetSearchAndA4KOnlyTitle() {
		runBlocking {
			val seerr = app.container.seerr
			// Core accepts a key of 16 to 128 characters.
			seerr.save("http://seerr.local:5055", "k".repeat(40))
			seerr.setRealFilmsOnly(true)
			seerr.setOn(true)
			seerr.setVerified(true)
		}
		show()
		openLibrary()
		click(hasTestTag(LibraryTags.Requests))
		await(hasContentDescription("Spring", substring = true))
		settle("discover-phone")

		click(hasContentDescription("View") and hasClickAction())
		await(hasText("Real Films Only"))
		rule.waitForIdle()
		// The sheet is a window of its own, outside the one the test lays out.
		InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().saveScreenshot("discover-phone-view")
		InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(BACK)
		rule.waitUntilDoesNotExist(hasText("Real Films Only"), LoadMillis)

		click(hasContentDescription("Spring", substring = true) and hasClickAction())
		await(hasText("Request in 4K"))
		settle("discover-phone-title-4k")
		InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(BACK)

		await(hasSetTextAction())
		rule.onNode(hasSetTextAction()).performTextInput("Wing")
		await(hasContentDescription("Wing It!", substring = true))
		settle("discover-phone-search")
	}

	@Test
	fun theProfilePicker() {
		show()
		click(hasContentDescription("Settings") and hasClickAction())
		click(hasText("Switch profile") and hasClickAction())
		rule.waitUntil(LoadMillis) { app.container.session.state.value.homeUsers.size > 1 }
		settle("settings-phone-profiles")
	}

	private fun show() {
		val container = app.container
		val theme = container.themes.resolve(LucentTheme.DEFAULT_DARK, ThemeMode.Dark)
		rule.setContent {
			DeviceWindow(Device.Phone) {
				MarqueeTheme(theme, container.typography) {
					MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = ThemeMode.Dark), onTheme = {})
				}
			}
		}
	}

	private fun openLibrary() = click(
		SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and (hasText("Library") or hasContentDescription("Library")),
	)

	private fun settle(name: String) {
		app.art.awaitSettled(rule)
		rule.saveWindow(name)
	}

	private fun await(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, LoadMillis)

	private fun click(matcher: SemanticsMatcher) {
		await(matcher)
		rule.onAllNodes(matcher).onFirst().performClick()
	}

	private companion object {
		const val LoadMillis = 20_000L
		const val BACK = android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
	}
}
