package com.nphil.marquee.testing

import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource
import kotlin.math.roundToInt

/**
 * The windows the review screenshots are taken in, whatever screen the emulator has. [file] is the word that names
 * the window in a screenshot's file name. The app tells a phone from a tablet by width alone, so a portrait tablet
 * still gets the sidebar. [dpi] is the density a display of that size gets from [DeviceDisplay].
 */
enum class Device(val file: String, val size: DpSize, val dpi: Int) {
	Phone("phone", DpSize(411.dp, 891.dp), 420),
	Tablet("tablet", DpSize(1280.dp, 800.dp), 240),
	TabletPortrait("tablet-portrait", DpSize(800.dp, 1280.dp), 240),
	;

	override fun toString() = file
}

private const val WindowTag = "review.window"

/**
 * Lays [content] out in a window of [device]'s size: the layout sees that many dp, at a density that fits the
 * emulator's screen without clipping. What [saveWindow] captures is exactly this window.
 */
@Composable
fun DeviceWindow(device: Device, content: @Composable () -> Unit) = DeviceWindow(device.size, content)

/** The same in a window of any [size]. */
@Composable
fun DeviceWindow(size: DpSize, content: @Composable () -> Unit) {
	DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) {
		Box(Modifier.fillMaxSize().testTag(WindowTag)) { content() }
	}
}

/**
 * Makes the emulator's own display [device]'s, [turned] on its other side or not, with [fontScale] as its text size, and puts it back afterwards. A menu, a
 * panel or a sheet is a window of its own: [DeviceWindow] does not reach it, so it would show at the emulator's size
 * over a page laid out at another. A test that pictures one uses this rule before its compose rule, and [WholeWindow].
 */
class DeviceDisplay(private val device: Device, private val fontScale: Float = 1f, private val turned: Boolean = false) : ExternalResource() {
	private val context = InstrumentationRegistry.getInstrumentation().targetContext

	override fun before() {
		val scale = device.dpi / 160f
		val size = if (turned) DpSize(device.size.height, device.size.width) else device.size
		val width = (size.width.value * scale).roundToInt()
		val height = (size.height.value * scale).roundToInt()
		// The emulator's launcher can hang on the change, and the system's word on that would cover every picture. The
		// system reads the setting when its display changes; one already up is closed.
		shell("settings put global hide_error_dialogs 1")
		shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
		shell("wm size ${width}x$height")
		shell("wm density ${device.dpi}")
		shell("settings put system font_scale $fontScale")
		// The first full screen page of an emulator is covered by the system's own hint, which takes the focus.
		shell("settings put secure immersive_mode_confirmations confirmed")
		check(holds {
			val real = DisplayMetrics().also { @Suppress("DEPRECATION") display.getRealMetrics(it) }
			real.widthPixels == width && real.heightPixels == height
		}) { "the display did not become $width x $height" }
		// Size, density and text size reach the app one by one, and each starts an open activity over without the test's
		// content, so the test begins once nothing has changed for a while.
		var seen = Configuration(context.resources.configuration)
		var since = SystemClock.uptimeMillis()
		check(holds {
			val now = context.resources.configuration
			if (now != seen) {
				seen = Configuration(now)
				since = SystemClock.uptimeMillis()
			}
			now.densityDpi == device.dpi && now.fontScale == fontScale && now.screenWidthDp == size.width.value.roundToInt() &&
				SystemClock.uptimeMillis() - since > STEADY_MS
		}) { "the app was not told of the display: ${context.resources.configuration}" }
	}

	override fun after() {
		shell("settings put system font_scale 1.0")
		shell("wm density reset")
		shell("wm size reset")
		holds { context.resources.configuration.fontScale == 1f }
	}

	private val display get() = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

	/** Waits for [condition], for a while; whether it came true. */
	private fun holds(condition: () -> Boolean): Boolean {
		val end = SystemClock.uptimeMillis() + DISPLAY_MS
		while (!condition()) {
			if (SystemClock.uptimeMillis() > end) return false
			Thread.sleep(50)
		}
		return true
	}

	private companion object {
		const val DISPLAY_MS = 10_000L
		const val STEADY_MS = 1_500L
	}
}

/** [content] in the whole window of a display [DeviceDisplay] has set, for [saveWindow]. */
@Composable
fun WholeWindow(content: @Composable () -> Unit) {
	Box(Modifier.fillMaxSize().testTag(WindowTag)) { content() }
}

/** The window [DeviceWindow] laid out, for a test that captures it frame by frame. */
fun ComposeTestRule.deviceWindow(): SemanticsNodeInteraction = onNodeWithTag(WindowTag)

/** Saves the window [DeviceWindow] laid out as `<name>.png` among the review screenshots, once the frame has settled. */
fun ComposeTestRule.saveWindow(name: String) {
	waitForIdle()
	deviceWindow().saveScreenshot(name)
}
