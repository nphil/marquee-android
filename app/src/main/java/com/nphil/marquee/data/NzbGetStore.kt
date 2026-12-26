package com.nphil.marquee.data

import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.NzbGetLink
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
 * NZBGet, which says how fast a download runs and how long it has left: off until its switch in Settings is turned on.
 * The address and login belong to this installation, not to the signed-in Plex profile, and signing out leaves them.
 */
internal class NzbGetStore(private val settings: AppSettings, private val secrets: SecretStore, scope: CoroutineScope) {
	private val saved = MutableStateFlow<NzbGetLink?>(null)
	private val switched = MutableStateFlow(false)
	private val changing = Mutex()
	private val loading = scope.async {
		saved.value = withContext(Dispatchers.IO) {
			secrets.read(KEY)?.let { encoded -> runCatching { CoreJson.decodeFromString(NzbGetLink.serializer(), encoded) }.getOrNull() }
		}
		switched.value = settings.nzbgetEnabled.first()
	}

	val link = saved.asStateFlow()

	/** The switch. */
	val on = switched.asStateFlow()

	/** The connection to ask, or null while the switch is off or nothing is saved. */
	suspend fun active(): NzbGetLink? {
		loading.await()
		return saved.value.takeIf { switched.value }
	}

	/** Keeps a new address or login, and forgets it when null. The switch stays as it is. */
	suspend fun save(link: NzbGetLink?) = change {
		if (saved.value == link) return@change
		withContext(Dispatchers.IO) { secrets.write(KEY, link?.let { CoreJson.encodeToString(NzbGetLink.serializer(), it) }) }
		saved.value = link
	}

	suspend fun turn(on: Boolean) = change {
		settings.setNzbgetEnabled(on)
		switched.value = on
	}

	private suspend fun change(work: suspend () -> Unit) {
		loading.await()
		changing.withLock { work() }
	}

	private companion object {
		const val KEY = "nzbget"
	}
}
