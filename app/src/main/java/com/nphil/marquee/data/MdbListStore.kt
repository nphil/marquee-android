package com.nphil.marquee.data

import com.nphil.marquee.BuildConfig
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.MdbListLink
import com.nphil.marquee.core.mdblistForget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * MDBList, the scores of IMDb, critics and audiences: off until its switch in Settings is turned on. The key belongs to
 * this installation, not to the signed-in Plex profile. Core keeps the scores in the app's cache directory, so titles
 * seen before cost none of the day's calls.
 */
internal class MdbListStore(
	private val core: MarqueeCore,
	private val settings: AppSettings,
	private val secrets: SecretStore,
	private val cache: File,
	scope: CoroutineScope,
) {
	private val saved = MutableStateFlow<String?>(null)
	private val switched = MutableStateFlow(false)
	private val changing = Mutex()
	private val loading = scope.async {
		saved.value = withContext(Dispatchers.IO) { secrets.read(KEY) }
		switched.value = settings.mdblistEnabled.first()
	}

	val key = saved.asStateFlow()

	/** The switch. */
	val on = switched.asStateFlow()

	/** The switch is on and there is a key. */
	val enabled: StateFlow<Boolean> =
		combine(saved, switched) { key, on -> on && key != null }.stateIn(scope, SharingStarted.Eagerly, false)

	/** What to ask with, or null while the switch is off or there is no key. */
	suspend fun active(): MdbListLink? {
		loading.await()
		return saved.value?.takeIf { switched.value }?.let(::link)
	}

	fun link(key: String) = MdbListLink(key, "Marquee/${BuildConfig.VERSION_NAME}", cache.path)

	/** Keeps a new key, and forgets it with the kept scores when null. The switch stays as it is. */
	suspend fun save(key: String?) = change {
		val before = saved.value
		if (before == key) return@change
		withContext(Dispatchers.IO) { secrets.write(KEY, key) }
		saved.value = key
		if (key == null && before != null) core.mdblistForget(link(before))
	}

	suspend fun turn(on: Boolean) = change {
		settings.setMdblistEnabled(on)
		switched.value = on
	}

	private suspend fun change(work: suspend () -> Unit) {
		loading.await()
		changing.withLock { work() }
	}

	private companion object {
		const val KEY = "mdblist"
	}
}
