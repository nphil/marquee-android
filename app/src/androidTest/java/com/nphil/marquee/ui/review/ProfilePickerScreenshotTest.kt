package com.nphil.marquee.ui.review

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.nphil.marquee.testing.AppDrive
import com.nphil.marquee.testing.Device
import com.nphil.marquee.testing.DeviceWindow
import com.nphil.marquee.testing.SignedInToFake
import com.nphil.marquee.testing.saveWindow
import com.nphil.marquee.ui.MarqueeApp
import com.nphil.marquee.ui.theme.LucentTheme
import com.nphil.marquee.ui.theme.MarqueeTheme
import com.nphil.marquee.ui.theme.ThemeChoice
import com.nphil.marquee.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test

/** The profile picker in a phone window, over the fake Plex of core/UITests/FakePlex. */
class ProfilePickerScreenshotTest {
	@get:Rule(order = 0)
	val app = SignedInToFake()

	@get:Rule(order = 1)
	val rule = createComposeRule()

	@Test
	fun theProfilePicker() = with(AppDrive(rule, Device.Phone)) {
		val container = app.container
		val theme = container.themes.resolve(LucentTheme.DEFAULT_DARK, ThemeMode.Dark)
		rule.setContent {
			DeviceWindow(Device.Phone) {
				MarqueeTheme(theme, container.typography) {
					MarqueeApp(container, ThemeChoice(matchSystem = false, fixedMode = ThemeMode.Dark), onTheme = {})
				}
			}
		}
		settings()
		click(hasText("Switch profile") and hasClickAction())
		rule.waitUntil(20_000) { app.container.session.state.value.homeUsers.size > 1 }
		app.art.awaitSettled(rule)
		rule.saveWindow("settings-phone-profiles")
	}
}
