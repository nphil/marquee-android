package com.nphil.marquee.profile

import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.MRayLink
import com.nphil.marquee.fakeplex.router.FakeReply
import com.nphil.marquee.fakeplex.router.FakeRequest
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * [ProfilingApplication] with Seerr and M-Ray connected and one film that plays, for the walk through the optimised
 * build (baselineprofile's ReleaseWalk). The film is silence, and M-Ray finds one of its cast in it, so that the way
 * from a paused film through a performer to another title is there to walk.
 */
class WalkApplication : ProfilingApplication() {
	private val silence by lazy { silence(seconds = 600) }

	override fun createContainer(): AppContainer {
		fake.stand = { if (it.host == "mray.local") mray(it) else null }
		return super.createContainer().also { container ->
			// Not waited for: the pages follow the switches as they would when a person turned them on.
			thread {
				runBlocking {
					// Core accepts a key of 16 to 128 characters.
					container.seerr.save("http://seerr.local:5055", "k".repeat(40))
					container.seerr.setVerified(true)
					container.seerr.setOn(true)
					container.mray.save(MRayLink("http://mray.local:8080", "fake-mray-token"))
					container.mray.turnOn()
				}
			}
		}
	}

	override fun fixture(path: String): ByteArray? = if (path == FILM) silence else super.fixture(path)

	private fun mray(request: FakeRequest): FakeReply {
		val body = when (request.path) {
			"/v1/scene" -> SCENE
			"/v1/photos" -> """{"status":"ready","photos":[]}"""
			"/v1/prepare" -> "{}"
			else -> """{"ok":true,"version":"1.0","enabled":true,"amazon":{"configured":false}}"""
		}
		return FakeReply(200, body.toByteArray(), "application/json")
	}

	private companion object {
		/** The file of Cosmos Laundromat, the one film of the fixtures whose cast has a page each. */
		const val FILM = "pms/library/parts/1041/file.mp4.bin"
		const val SCENE =
			"""{"status":"ready","frame":{"position_ms":1000,"width":1920,"height":1080},
			"faces":[{"tmdb_person_id":9501,"name":"Milo Vale","character":"The Salesman","confidence":0.99,"box":{"x":0.2,"y":0.2,"w":0.12,"h":0.28},"voice":false}],
			"cast":[],"trivia":[]}"""

		/** Silence as an 8 kHz mono 16-bit PCM WAV, which Media3 plays without a video decoder. */
		fun silence(seconds: Int): ByteArray {
			val rate = 8_000
			val data = rate * 2 * seconds
			return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN).apply {
				put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
				put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
				put("data".toByteArray()).putInt(data)
			}.array()
		}
	}
}
