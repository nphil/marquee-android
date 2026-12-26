package com.nphil.marquee.data

import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.YatteeLink
import com.nphil.marquee.core.yatteeApply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The YouTube trailers plugin: off until its switch in Settings is turned on. The Yattee server and its login belong to
 * this installation, not to the signed-in Plex profile, and signing out leaves them. Core is handed every change and asks
 * the server nothing while the switch is off or a field is missing.
 */
internal class YatteeStore(
	private val core: MarqueeCore,
	private val settings: AppSettings,
	private val secrets: SecretStore,
	scope: CoroutineScope,
) {
	private val saved = MutableStateFlow<YatteeLink?>(null)
	private val switched = MutableStateFlow(false)
	private val changing = Mutex()
	private val loading = scope.async {
		val link = withContext(Dispatchers.IO) {
			secrets.read(KEY)?.let { encoded -> runCatching { CoreJson.decodeFromString(YatteeLink.serializer(), encoded) }.getOrNull() }
		}
		val on = settings.yatteeEnabled.first()
		// Off or without a server Core has nothing to be told, so the switch costs a start nothing.
		if (on && link != null) core.yatteeApply(true, link)
		saved.value = link
		switched.value = on
	}

	val link = saved.asStateFlow()

	/** The switch. */
	val on = switched.asStateFlow()

	/** The switch is on and there is a server to ask. */
	val active: Boolean get() = switched.value && saved.value != null

	/** Returns once Core has the saved server. */
	suspend fun ready() = loading.await()

	/** Keeps a new server or login, and forgets it when null. The switch stays as it is. */
	suspend fun save(link: YatteeLink?) = change {
		if (saved.value == link) return@change
		withContext(Dispatchers.IO) { secrets.write(KEY, link?.let { CoreJson.encodeToString(YatteeLink.serializer(), it) }) }
		saved.value = link
		core.yatteeApply(switched.value, link)
	}

	suspend fun turn(on: Boolean) = change {
		settings.setYatteeEnabled(on)
		switched.value = on
		core.yatteeApply(on, saved.value)
	}

	private suspend fun change(work: suspend () -> Unit) {
		ready()
		changing.withLock { work() }
	}

	private companion object {
		const val KEY = "yattee"
	}
}
