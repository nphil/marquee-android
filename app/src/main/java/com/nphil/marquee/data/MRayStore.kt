package com.nphil.marquee.data

import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.MRayConnection
import com.nphil.marquee.core.MRayLink
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.mrayApply
import com.nphil.marquee.core.mrayTurnOn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The M-Ray plugin: off until its switch in Settings is turned on with a server and token saved. They belong to this
 * installation, not to the signed-in Plex profile, and signing out leaves them. [on] turns true only once Core has the
 * server, and false before Core drops it, so nothing is asked of Core while it is off.
 */
internal class MRayStore(
	private val core: MarqueeCore,
	private val settings: AppSettings,
	private val secrets: SecretStore,
	/** Where Core keeps the numbers of the facts read on this device. */
	private val readFile: File,
	scope: CoroutineScope,
) {
	private val saved = MutableStateFlow<MRayLink?>(null)
	private val active = MutableStateFlow(false)
	private val changing = Mutex()
	private val loading = scope.async(Dispatchers.IO) {
		saved.value = secrets.read(KEY)?.let { encoded ->
			runCatching { CoreJson.decodeFromString(MRayLink.serializer(), encoded) }.getOrNull()
		}
	}

	val link = saved.asStateFlow()

	/** The switch is on and there is a server to ask. */
	val on = active.asStateFlow()

	init {
		scope.launch {
			changing.withLock {
				val link = current()
				if (link != null && settings.mrayEnabled.first()) {
					apply(true, link)
					active.value = true
				}
			}
		}
	}

	suspend fun current(): MRayLink? {
		loading.await()
		return saved.value
	}

	/** Keeps a new server or token, and forgets both when null; M-Ray is then off. */
	suspend fun save(link: MRayLink?) = changing.withLock {
		if (current() == link) return@withLock
		withContext(Dispatchers.IO) { secrets.write(KEY, link?.let { CoreJson.encodeToString(MRayLink.serializer(), it) }) }
		saved.value = link
		if (!active.value) return@withLock
		if (link == null) off() else apply(true, link)
	}

	/** Turns M-Ray on here and on its server. A server that does not answer now is asked again at the next pause. */
	suspend fun turnOn(): MRayConnection? {
		val link = changing.withLock {
			current()?.also {
				settings.setMRayEnabled(true)
				apply(true, it)
				active.value = true
			}
		}
		// Outside the lock: a server that takes its time does not keep the switch from being turned off again.
		return link?.let { core.mrayTurnOn(it) }
	}

	/** Turns it off on this device only: others share the server. */
	suspend fun turnOff() = changing.withLock { off() }

	private suspend fun off() {
		active.value = false
		settings.setMRayEnabled(false)
		apply(false, null)
	}

	private suspend fun apply(on: Boolean, link: MRayLink?) = core.mrayApply(on, link, readFile.path)

	private companion object {
		const val KEY = "mray"
	}
}
