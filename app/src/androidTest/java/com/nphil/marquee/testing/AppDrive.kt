package com.nphil.marquee.testing

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.platform.app.InstrumentationRegistry
import com.nphil.marquee.core.ArrKind
import com.nphil.marquee.core.ArrLink
import com.nphil.marquee.core.NzbGetLink
import com.nphil.marquee.fakeplex.router.FakeReply
import kotlinx.coroutines.runBlocking
import kotlin.math.roundToInt

/** Drives the app's own root the way a person does, in a window of [device]. */
class AppDrive(private val rule: ComposeTestRule, var device: Device) {
	private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation

	fun await(matcher: SemanticsMatcher) = rule.waitUntilAtLeastOneExists(matcher, LOAD_MS)

	fun awaitGone(matcher: SemanticsMatcher) = rule.waitUntilDoesNotExist(matcher, LOAD_MS)

	fun click(matcher: SemanticsMatcher) {
		await(matcher)
		rule.onAllNodes(matcher).onFirst().performClick()
	}

	fun hold(matcher: SemanticsMatcher) {
		await(matcher)
		rule.onAllNodes(matcher).onFirst().performTouchInput { longClick() }
	}

	/** Scrolls whatever list has [matcher] until it shows. */
	fun reveal(matcher: SemanticsMatcher) {
		val lists = rule.onAllNodes(hasScrollToNodeAction())
		rule.waitUntil(LOAD_MS) {
			repeat(lists.fetchSemanticsNodes().size) { runCatching { lists[it].performScrollToNode(matcher) } }
			rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
		}
	}

	/** Opens a place: a tab of the bar or the rail, else an entry of the profile menu (phone) or Home's title menu (tablet). */
	fun place(label: String) {
		await(tab("Home"))
		if (rule.onAllNodes(tab(label)).fetchSemanticsNodes().isNotEmpty()) return click(tab(label))
		click(tab("Home"))
		click(if (device == Device.Phone) hasContentDescription(PROFILE) else hasClickLabel("Open a place"))
		click(hasText(label) and hasClickAction())
	}

	fun settings() {
		if (device == Device.Phone) {
			click(tab("Home"))
			click(hasContentDescription(PROFILE))
			click(hasText("Settings") and hasClickAction())
		} else {
			click(hasContentDescription("Settings") and hasClickAction())
		}
	}

	fun settingsPage(row: String) {
		settings()
		await(hasText("Account"))
		val matcher = hasText(row) and hasClickAction()
		reveal(matcher)
		click(matcher)
	}

	/** Pulls the page's list down, which asks again. */
	fun pull() {
		rule.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeDown() }
		rule.waitForIdle()
	}

	fun back() {
		rule.waitForIdle()
		automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
		rule.waitForIdle()
	}

	/** The window with whatever menu, panel or sheet is over it; those are windows of their own, outside [saveWindow]. */
	fun saveScreen(name: String) {
		rule.waitForIdle()
		Thread.sleep(SETTLE_MS)
		val screen = automation.takeScreenshot()
		val window = rule.deviceWindow().fetchSemanticsNode().boundsInWindow
		val left = window.left.roundToInt().coerceIn(0, screen.width - 1)
		val top = window.top.roundToInt().coerceIn(0, screen.height - 1)
		val right = window.right.roundToInt().coerceIn(left + 1, screen.width)
		val bottom = window.bottom.roundToInt().coerceIn(top + 1, screen.height)
		Bitmap.createBitmap(screen, left, top, right - left, bottom - top).saveScreenshot(name)
	}

	private fun tab(label: String) =
		SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and (hasText(label) or hasContentDescription(label))

	private companion object {
		/** Long enough for the emulator's first frames and the fixtures' answers. */
		const val LOAD_MS = 20_000L

		/** A window's own opening animation runs on the system's clock. */
		const val SETTLE_MS = 600L
		const val PROFILE = "Your places and Settings"
	}
}

fun hasClickLabel(label: String) = SemanticsMatcher("clicks to \"$label\"") {
	it.config.getOrNull(SemanticsActions.OnClick)?.label == label
}

/** Caminandes as a server that matched it holds it: with the number Seerr knows it by. */
fun SignedInToFake.matchTheSeries() {
	fake.stand = { request ->
		if (request.path != "/library/metadata/201") null else fake.router.answer(request)?.let { reply ->
			val matched = reply.body.decodeToString().replaceFirst(Regex("\"title\"\\s*:\\s*\"Caminandes\""), "$0,\"Guid\":[{\"id\":\"tmdb://9201\"}]")
			FakeReply(reply.status, matched.toByteArray(), reply.contentType)
		}
	}
}

/** Seerr as a person has set it up, from the fixtures. */
fun SignedInToFake.connectSeerr() = runBlocking {
	// Core accepts a key of 16 to 128 characters.
	container.seerr.save("http://seerr.local:5055", "k".repeat(40))
	container.seerr.setVerified(true)
	container.seerr.setOn(true)
}

/** Seerr and everything that tells more about a request. */
fun SignedInToFake.connectServices() {
	connectSeerr()
	runBlocking {
		container.arrServices.save(ArrKind.Radarr, ArrLink("http://radarr.local:7878", "a".repeat(32)))
		container.arrServices.save(ArrKind.Sonarr, ArrLink("http://sonarr.local:8989", "b".repeat(32)))
		container.nzbget.save(NzbGetLink("http://nzbget.local:6789", "viewer", "fakefakefake"))
		container.nzbget.turn(true)
		container.mdblist.save("f".repeat(32))
		container.mdblist.turn(true)
	}
}

/** As a new installation has them: every service off and forgotten. */
fun SignedInToFake.disconnectServices() = runBlocking {
	container.seerr.forget()
	container.seerr.setOn(false)
	container.arrServices.save(ArrKind.Radarr, null)
	container.arrServices.save(ArrKind.Sonarr, null)
	container.nzbget.save(null)
	container.nzbget.turn(false)
	container.mdblist.save(null)
	container.mdblist.turn(false)
}
