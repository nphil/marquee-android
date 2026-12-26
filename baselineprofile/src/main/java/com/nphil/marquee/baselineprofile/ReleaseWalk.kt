package com.nphil.marquee.baselineprofile

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * A walk through the build R8 has optimised as it does the shipped one, for what the instrumented tests, which run the
 * debug build, cannot see: every kind of title page in each window, automatic backup through the system's own folder
 * picker, across restarts, and a subtitle preset saved and kept across one. It runs against benchmarkRelease (its WalkApplication answers from the fixtures) and only
 * when asked for with the argument `releaseWalk`, as the profile run would otherwise pick it up.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseWalk {
	private enum class Window(val file: String, val pixels: String, val density: Int, val text: Float = 1f, val rail: Boolean = false) {
		Phone("phone", "1080x2400", 420),
		PhoneLargest("phone-largest", "1080x2400", 420, text = 2f),
		Tablet("tablet", "1920x1200", 240, rail = true),
	}

	private val app = ProfileTarget.packageName
	private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
	private var window = Window.Phone

	/** The process the walk started; another one in its place means that Marquee died on the way. */
	private var process = ""

	@Before
	fun setUp() {
		assumeTrue(InstrumentationRegistry.getArguments().getString("releaseWalk") == "true")
		shell("logcat -b crash -c")
		// The system's "Viewing full screen" bubble would lie over the player.
		shell("settings put secure immersive_mode_confirmations confirmed")
		shell("mkdir -p $SHOTS")
		shell("pm clear $app")
	}

	@After
	fun tearDown() {
		shell("wm size reset")
		shell("wm density reset")
		shell("settings put system font_scale 1.0")
		shell("rm -r $FOLDER $EMPTY")
	}

	@Test
	fun titlesOnAPhone() = titles(Window.Phone)

	@Test
	fun titlesOnAPhoneInTheLargestText() = titles(Window.PhoneLargest)

	@Test
	fun titlesOnATablet() = titles(Window.Tablet)

	private fun titles(shape: Window) {
		show(shape)
		launch()
		see("Continue Watching")
		shot("home")

		// The season and the episode through Home's own menu.
		val card = reveal(".*Gran Dillama.*")
		card.longClick()
		page("season", expect = "Episodes") { tap("Go to Season") }

		place("Discover")
		page("discover-movie", expect = "Wing It!.*") { open("Wing It!.*") }
		place("Discover")
		search("Northbound")
		page("discover-series", expect = "Northbound.*") { open("(Open )?Northbound.*") }
		leaveSearch()

		place("Movies")
		page("movie", expect = "Big Buck Bunny.*") { open("Big Buck Bunny.*") }

		place("TV Shows")
		page("show", expect = "Caminandes.*") {
			open("Caminandes.*")
			see("Back")
			page("episode", expect = ".*Gran Dillama.*") { open(".*Gran Dillama.*") }
		}

		place("Watchlist")
		page("watchlist-movie", expect = "Wing It!.*") { open("Wing It!.*") }

		place("Movies")
		page("from-a-performer", expect = "Tears of Steel.*") {
			open("Cosmos Laundromat.*")
			see("Back")
			tap("Play")
			performer().click()
			see("Also in your libraries")
			shot("performer")
			open("Tears of Steel.*")
		}
	}

	/** Pauses the film and waits for the name M-Ray puts on it. Its controls hide by themselves, so what shows decides the next tap. */
	private fun performer(): UiObject2 {
		val end = SystemClock.uptimeMillis() + LOAD_MS
		while (SystemClock.uptimeMillis() < end) {
			alive("in the player")
			SystemClock.sleep(1_000)
			find("Milo Vale.*")?.let { return it }
			val pause = find("Pause")
			when {
				pause != null -> runCatching { pause.click() }
				find("Play") == null -> device.click(device.displayWidth / 2, device.displayHeight / 2)
			}
		}
		throw missing("Milo Vale on the paused film")
	}

	@Test
	fun automaticBackup() {
		shell("mkdir -p $FOLDER $EMPTY")
		show(Window.Phone)
		launch()
		backupPage()
		states("backup-off")

		// Switching it on asks for the passphrase it cannot do without, then goes on to the folder.
		tap("Automatic Backup")
		see("Recovery Passphrase")
		type(0, PASSPHRASE)
		type(1, PASSPHRASE)
		shot("backup-passphrase")
		tap("Save")
		pickFolder(FOLDER, shot = "backup-picker")
		see("This device › Documents › ${FOLDER.substringAfterLast('/')}")
		var saved = awaitNewer(null, "the first backup")
		check(PREVIOUS !in files()) { "a first backup has nothing to keep as the one before it" }
		states("backup-on")

		changeSetting()
		device.pressHome()
		saved = awaitNewer(saved, "the backup of a changed setting on leaving")
		check(PREVIOUS in files()) { "the backup before it was not kept" }

		// After a restart the folder is still open to it, and it saves by itself while in use.
		launch()
		changeSetting()
		saved = awaitNewer(saved, "the backup of a changed setting after a restart, with Marquee in front")

		// A file by the name used up to 0.20.0 gives way to the new one.
		shell("find $FOLDER -name *previous* -delete")
		shell("find $FOLDER -name $CURRENT_GLOB -exec mv {} $FOLDER/$OLD ;")
		check(files().keys == setOf(OLD)) { "the walk could not rename the file: ${files().keys}" }
		launch()
		changeSetting()
		device.pressHome()
		saved = awaitNewer(null, "the backup under its new name")
		check(OLD !in files()) { "the old name stayed beside the new one" }

		// The file taken away comes back without a setting changing.
		shell("find $FOLDER -type f -delete")
		launch()
		backupPage()
		saved = awaitNewer(null, "the deleted backup made again")

		// The folder taken away is said, not passed over.
		shell("rm -r $FOLDER")
		launch()
		openSettings()
		reveal("Backup & Sync")
		see("Needs attention", LOAD_MS * 2)
		backupPage()
		see("Marquee can no longer reach that folder.*")
		states("backup-missing")
		shell("mkdir -p $FOLDER")
		reveal("Save Somewhere Else…").click()
		pickFolder(FOLDER)
		saved = awaitNewer(null, "the backup in the folder chosen again")
		awaitGone("Marquee can no longer reach that folder.*")

		// A new device carries on with the backup of the one before it.
		shell("pm clear $app")
		launch()
		backupPage()
		reveal("Use an Existing Backup…").click()
		pickFolder(EMPTY)
		see("That folder has no automatic backup in it.*")
		shot("backup-none-in-folder")
		reveal("Use an Existing Backup…").click()
		pickFolder(FOLDER)
		reveal("Restore That Backup")
		check(files()[CURRENT] == saved) { "the earlier backup was replaced before anyone chose" }
		states("backup-earlier")
		reveal("Restore That Backup").click()
		type(0, PASSPHRASE)
		tap("Open Backup")
		see("Made On")
		shot("backup-restore")
		tap("Restore…")
		see("Restore this backup\\?")
		// The dialog under this one has the same word for its title.
		device.findObjects(By.text("Restore")).last { text -> generateSequence(text) { it.parent }.any { it.isClickable } }.click()
		see("Close Marquee").click()
		launch()
		changeSetting()
		device.pressHome()
		awaitNewer(saved, "the restored device's own backup")
		launch()
		backupPage()
		check(find("Restore That Backup") == null) { "the restored backup is offered again" }
		shot("backup-restored")
	}

	@Test
	fun subtitlePresets() {
		show(Window.Phone)
		launch()
		openSettings()
		reveal("Subtitle Style").click()
		tap("Classic")
		reveal("Bold").click()
		tap("Save as Preset")
		namePreset("Evening")
		see("Options for Evening")
		shot("subtitle-preset-saved")

		launch()
		openSettings()
		reveal("Subtitle Style")
		see("Evening")
		reveal("Subtitle Style").click()
		tap("Options for Evening")
		tap("Rename")
		namePreset("Late")
		tap("Options for Late")
		tap("Delete")
		awaitGone("Options for Late")
		tap("Undo")
		see("Options for Late")
		shot("subtitle-preset-kept")
	}

	private fun namePreset(name: String) {
		type(0, name)
		// Core looks at the name before it can be saved.
		SystemClock.sleep(SETTLE_MS)
		tap("Save")
	}

	/** The backup page as it is now, on a phone and on a tablet. */
	private fun states(name: String) {
		shot(name)
		show(Window.Tablet)
		backupPage()
		// The window grew with the page open: the list has to have come beside it.
		check(all("Settings").any { !onEdge(it) }) { "a wider window left the page of Settings alone" }
		shot(name)
		show(Window.Phone)
		backupPage()
	}

	private fun backupPage() {
		if (find("Automatic Backup") != null) return
		if (find("Backup & Sync") == null) openSettings()
		reveal("Backup & Sync", x = if (window.rail) LIST_X else 0.5f).click()
		see("Automatic Backup")
	}

	private fun openSettings() {
		if (window.rail) return tap("Settings")
		backTo(PROFILE)
		tap(PROFILE)
		tap("Settings")
		SystemClock.sleep(SETTLE_MS)
	}

	private fun changeSetting() {
		openSettings()
		reveal("Scroll Indicators").click()
	}

	/** The system's folder picker, which Marquee opens in Documents. */
	private fun pickFolder(folder: String, shot: String? = null) {
		tap(folder.substringAfterLast('/'))
		see("(?i)use this folder")
		SystemClock.sleep(SETTLE_MS)
		shot?.let(::shot)
		tap("(?i)use this folder")
		tap("(?i)allow")
	}

	/** The backup files in the folder by name, each with its digest: a backup is sealed anew each time, so a new one never has the old one's. */
	private fun files(): Map<String, String> = shell("find $FOLDER -type f -exec md5sum {} +").lines()
		.filter { "$FOLDER/" in it }
		.associate { it.substringAfterLast('/').trim() to it.substringBefore(' ') }

	/** The file once it is another one than [than] and has stopped changing: a look while it is being written finds half of it. */
	private fun awaitNewer(than: String?, what: String): String {
		val end = SystemClock.uptimeMillis() + SAVE_MS
		var last: String? = null
		var since = 0L
		while (SystemClock.uptimeMillis() < end) {
			val now = files()[CURRENT]
			if (now != last) {
				last = now
				since = SystemClock.uptimeMillis()
			} else if (now != null && now != than && SystemClock.uptimeMillis() - since >= WRITTEN_MS) {
				return now
			}
			SystemClock.sleep(500)
		}
		throw missing("$what; the folder holds ${files()}")
	}

	// Getting about

	private fun show(shape: Window) {
		window = shape
		shell("settings put system font_scale ${shape.text}")
		shell("wm density ${shape.density}")
		shell("wm size ${shape.pixels}")
		SystemClock.sleep(2 * SETTLE_MS)
	}

	private fun launch() {
		shell("am force-stop $app")
		shell("am start -W -n $app/com.nphil.marquee.MainActivity")
		process = shell("pidof $app").trim()
		see("Home")
	}

	/** Opens a title's page, looks at it, goes down it and back up, and leaves it, the app alive all along. */
	private fun page(name: String, expect: String, open: () -> Unit) {
		open()
		see("Back")
		see(expect)
		SystemClock.sleep(SETTLE_MS)
		shot(name)
		repeat(3) { ProfileTarget.scroll(device, down = true) }
		alive("going down $name")
		repeat(3) { ProfileTarget.scroll(device, down = false) }
		alive("going up $name")
		back()
		alive("leaving $name")
	}

	/** A tab of the bar or the rail, else an entry of the profile's menu (phone) or of Home's title (tablet). */
	private fun place(name: String) {
		backTo("Home") { tab("Home") != null }
		val end = SystemClock.uptimeMillis() + SETTLE_MS
		do {
			tab(name)?.let {
				it.click()
				SystemClock.sleep(SETTLE_MS)
				return
			}
		} while (SystemClock.uptimeMillis() < end)
		checkNotNull(tab("Home")).click()
		if (window.rail) {
			SystemClock.sleep(SETTLE_MS)
			device.findObjects(By.text("Home")).last { !onEdge(it) }.click()
		} else {
			tap(PROFILE)
		}
		tap(name)
		SystemClock.sleep(SETTLE_MS)
	}

	private fun tab(name: String): UiObject2? = all(name).firstOrNull(::onEdge)

	/** In the bar at the foot of a phone or the rail at the side of a tablet, where the tabs are. */
	private fun onEdge(it: UiObject2): Boolean = runCatching {
		val at = it.visibleCenter
		if (window.rail) at.x < device.displayWidth * RAIL else at.y > device.displayHeight * BAR
	}.getOrDefault(false)

	private fun search(text: String) {
		tap("Search")
		type(0, text)
		// Puts the keyboard away, which would lie over the results.
		device.pressKeyCode(KeyEvent.KEYCODE_ENTER)
	}

	private fun leaveSearch() {
		while (device.hasObject(FIELD)) back()
	}

	/** Types into the field at [index] of those on screen, from the top. */
	private fun type(index: Int, text: String) {
		val end = SystemClock.uptimeMillis() + LOAD_MS
		while (true) {
			val fields = device.findObjects(FIELD)
			if (fields.size > index) {
				fields.sortedBy { it.visibleCenter.y }[index].text = text
				return
			}
			if (SystemClock.uptimeMillis() > end) throw missing("a field to type in")
			SystemClock.sleep(200)
		}
	}

	private fun back() {
		device.pressBack()
		SystemClock.sleep(SETTLE_MS)
	}

	private fun backTo(what: String, there: () -> Boolean = { find(what) != null }) {
		repeat(6) {
			if (there()) return
			back()
		}
		if (!there()) throw missing(what)
	}

	// Looking and touching

	/** What is named [label], a pattern, by its text or its spoken name; what is typed in a field is not a name. */
	private fun all(label: String): List<UiObject2> {
		val pattern = Pattern.compile(label, Pattern.DOTALL)
		return (device.findObjects(By.text(pattern)) + device.findObjects(By.desc(pattern)))
			.filter { runCatching { it.className != "android.widget.EditText" }.getOrDefault(false) }
	}

	private fun find(label: String): UiObject2? = all(label).firstOrNull()

	private fun see(label: String, within: Long = LOAD_MS): UiObject2 {
		val end = SystemClock.uptimeMillis() + within
		while (SystemClock.uptimeMillis() < end) {
			find(label)?.let { return it }
			alive("waiting for $label")
			SystemClock.sleep(200)
		}
		throw missing(label)
	}

	private fun awaitGone(label: String) {
		val end = SystemClock.uptimeMillis() + LOAD_MS
		while (find(label) != null) {
			if (SystemClock.uptimeMillis() > end) error("$label did not go away")
			SystemClock.sleep(200)
		}
	}

	private fun tap(label: String) {
		repeat(2) {
			try {
				return see(label).click()
			} catch (_: StaleObjectException) {
				// Redrawn between finding and touching it.
			}
		}
		see(label).click()
	}

	/** Opens the title named [label], again when a page still filling in took the tap for the poster it replaced. */
	private fun open(label: String) {
		reveal(label).click()
		val end = SystemClock.uptimeMillis() + LOAD_MS / 4
		while (find("Back") == null && SystemClock.uptimeMillis() < end) SystemClock.sleep(200)
		if (find("Back") == null) reveal(label).click()
	}

	/** Goes down the page at [x] of its width, then back up it, until [label] is there to touch, clear of the bars. */
	private fun reveal(label: String, x: Float = 0.5f): UiObject2 {
		repeat(3 * SCREENFULS) { turn ->
			val end = SystemClock.uptimeMillis() + if (turn == 0) LOAD_MS / 2 else SETTLE_MS
			do {
				all(label).firstOrNull {
					runCatching { it.visibleCenter.y in (device.displayHeight / 12)..(device.displayHeight * 9 / 10) && !onEdge(it) }.getOrDefault(false)
				}?.let { return it }
			} while (SystemClock.uptimeMillis() < end && find(label) == null)
			alive("looking for $label")
			val at = (device.displayWidth * x).toInt()
			val low = device.displayHeight * 2 / 3
			val high = device.displayHeight / 3
			if (turn < SCREENFULS) device.swipe(at, low, at, high, 24) else device.swipe(at, high, at, low, 24)
			SystemClock.sleep(SETTLE_MS)
		}
		throw missing(label)
	}

	private fun alive(where: String) {
		if (shell("pidof $app").trim() != process) error("Marquee died $where:\n${shell("logcat -b crash -d -t 200")}")
	}

	private fun missing(what: String): Throwable {
		alive("before $what")
		shell("screencap -p $SHOTS/release-failed-${window.file}.png")
		val shown = device.findObjects(By.pkg(Pattern.compile(".*"))).mapNotNull { runCatching { it.text ?: it.contentDescription }.getOrNull() }
		return AssertionError("no $what in ${window.file}; on screen: $shown")
	}

	private fun shot(name: String) {
		device.waitForIdle()
		SystemClock.sleep(SETTLE_MS)
		alive("showing $name")
		shell("screencap -p $SHOTS/release-${window.file}-$name.png")
	}

	/** Runs [command] as the shell; it is split at spaces and knows no quotes. */
	private fun shell(command: String): String = device.executeShellCommand(command)

	private companion object {
		val FIELD: BySelector = By.clazz("android.widget.EditText")

		/** Long enough for the emulator's first frames and the fixtures' answers. */
		const val LOAD_MS = 40_000L

		/** Past the 20 seconds Marquee waits for more changes, on an emulator. */
		const val SAVE_MS = 60_000L

		/** How long a file has to stay the same to count as written. */
		const val WRITTEN_MS = 2_000L
		const val SETTLE_MS = 1_200L

		/** How far down a page is looked for something, in swipes; the way back up may start further down than that. */
		const val SCREENFULS = 9

		/** The parts of the window that hold a tablet's rail and a phone's bar, and where a tablet's list of settings is. */
		const val RAIL = 0.07f
		const val BAR = 0.9f
		const val LIST_X = 0.25f

		const val PROFILE = "Your places and Settings"
		const val PASSPHRASE = "orbit lantern velvet canoe"

		/** Where the emulator checks collect the review screenshots from. */
		const val SHOTS = "/sdcard/Download/marquee-review"
		const val FOLDER = "/sdcard/Documents/MarqueeWalk"
		const val EMPTY = "/sdcard/Documents/MarqueeEmpty"
		const val CURRENT = "Marquee Automatic Backup.marqueebackup"
		const val CURRENT_GLOB = "Marquee?Automatic?Backup.marqueebackup"
		const val PREVIOUS = "Marquee Automatic Backup (previous).marqueebackup"
		const val OLD = "Marquee.marqueebackup"
	}
}
