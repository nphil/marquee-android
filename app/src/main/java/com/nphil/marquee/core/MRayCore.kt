package com.nphil.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/** M-Ray's server and access token. The token goes only to that address and never into a log. */
@Serializable
internal data class MRayLink(val address: String, val token: String) {
	override fun toString() = "MRayLink"
}

/** The normalised address, or why it cannot be used: `scheme`, `host`, `plaintext` or `token`. */
@Serializable
internal data class MRayAddress(val address: String? = null, val problem: String? = null)

/** What the server said, in Core's words. */
@Serializable
internal data class MRayConnection(
	val enabled: Boolean? = null,
	val amazon: String? = null,
	val amazonUsage: String? = null,
	/** Why it could not be asked, as a sentence. */
	val problem: String? = null,
)

/** Core's words for M-Ray, the same in every app. */
@Serializable
internal data class MRayWords(
	val name: String,
	val row: String,
	val checking: String,
	val connected: String,
	val offNote: String,
	val finding: String,
)

@Serializable
internal data class MRayPerson(
	val id: String,
	val name: String,
	val firstName: String,
	val character: String? = null,
	val photo: String = "",
	/** The Plex person whose titles the card lists; null for someone this server does not know. */
	@SerialName("personID") val personId: String? = null,
	@SerialName("tmdbID") val tmdbId: Int? = null,
)

@Serializable
internal data class MRayRect(val x: Double, val y: Double, val width: Double, val height: Double)

@Serializable
internal data class MRaySize(val width: Double, val height: Double)

@Serializable
internal data class MRayInsets(val top: Double, val left: Double, val bottom: Double, val right: Double)

/** A face in the picture; [box] runs from 0 to 1 of the film picture. */
@Serializable
internal data class MRayFace(val person: MRayPerson, val box: MRayRect)

/** A fact; [id] is the server's number, to report it as read, and [source] the name to cite. Either can be missing. */
@Serializable
internal data class MRayTrivia(val id: Int? = null, val text: String, val source: String? = null, val url: String? = null)

@Serializable
internal enum class MRayPhase {
	@SerialName("hidden") Hidden,
	@SerialName("finding") Finding,
	@SerialName("ready") Ready,
	@SerialName("noFaces") NoFaces,
	@SerialName("ownCast") OwnCast,
}

/** What the pause screen shows, numbered so the next one can be waited for. */
@Serializable
internal data class MRayState(
	val revision: Int = 0,
	val phase: MRayPhase = MRayPhase.Hidden,
	val faces: List<MRayFace> = emptyList(),
	/** The people who are not tagged. */
	val cast: List<MRayPerson> = emptyList(),
	val trivia: List<MRayTrivia> = emptyList(),
	/** The film picture's size as the server read it. */
	val frame: MRaySize? = null,
	val isVoiceCast: Boolean = false,
)

@Serializable
internal enum class MRayTagStyle {
	@SerialName("tags") Tags,
	@SerialName("firstNames") FirstNames,
	@SerialName("chips") Chips,
}

/** What Core places the tags by, in dp of the window. */
@Serializable
internal data class MRayLayoutRequest(
	val faces: List<Face>,
	val picture: MRayRect,
	val screen: MRaySize,
	val safeArea: MRayInsets,
	val play: MRayRect,
	val keepOut: List<MRayRect>,
	/** Where the cast row stands if a face gets no tag. */
	val castRow: MRayRect? = null,
	val style: MRayTagStyle,
) {
	@Serializable
	internal data class Face(val id: String, val box: MRayRect, val fullSize: MRaySize, val firstNameSize: MRaySize)
}

@Serializable
internal data class MRayPlacement(
	val tags: List<Tag>,
	val usesFirstNames: Boolean,
	/** The people without a tag, those whose face found no room included. */
	val castRow: List<MRayPerson>,
) {
	@Serializable
	internal data class Tag(val id: String, val rect: MRayRect)
}

@Serializable
private data class MRayPlaced(val placement: MRayPlacement? = null)

/** What the player reports; Core decides what follows from it. */
internal enum class MRayEvent(val wire: String) { Playing("playing"), Paused("paused"), Seeking("seeking"), Closed("closed") }

internal suspend fun MarqueeCore.mrayWords(): MRayWords = call("mray.words", buildJsonObject {})

internal suspend fun MarqueeCore.mrayAddress(address: String, token: String): MRayAddress =
	call("mray.address", linkParams(address, token))

/** Hands Core the saved settings and the file it keeps the read facts in. Nothing is sent. */
internal suspend fun MarqueeCore.mrayApply(on: Boolean, link: MRayLink?, readFile: String) {
	call<JsonElement>("mray.apply", buildJsonObject {
		put("isOn", on)
		put("address", link?.address.orEmpty())
		put("token", link?.token.orEmpty())
		put("readFile", readFile)
	})
}

/** The fact numbered [id] was in view long enough: it is not shown again. */
internal suspend fun MarqueeCore.mrayRead(id: Int) {
	call<JsonElement>("mray.read", buildJsonObject { put("id", id) })
}

/** Turns M-Ray on here and on its server, and says how it stands. */
internal suspend fun MarqueeCore.mrayTurnOn(link: MRayLink): MRayConnection = call("mray.turnOn", linkParams(link.address, link.token))

internal suspend fun MarqueeCore.mrayStatus(): MRayConnection = call("mray.status", buildJsonObject {})

internal suspend fun MarqueeCore.mrayReport(event: MRayEvent, session: String? = null, positionMs: Long = 0) {
	call<JsonElement>("mray.player", buildJsonObject {
		put("event", event.wire)
		session?.let { put("session", it) }
		put("positionMs", positionMs)
	})
}

/** The first state after the one numbered [seen]. Core answers only when there is one. */
internal suspend fun MarqueeCore.mrayNext(seen: Int): MRayState = call("mray.next", buildJsonObject { put("seen", seen) })

/** Where the tags of the state numbered [revision] go; null when that state has passed. */
internal suspend fun MarqueeCore.mrayPlace(revision: Int, request: MRayLayoutRequest): MRayPlacement? =
	call<MRayPlaced>("mray.place", buildJsonObject {
		put("revision", revision)
		put("request", CoreJson.encodeToJsonElement(request))
	}).placement

private fun linkParams(address: String, token: String) = buildJsonObject {
	put("address", address)
	put("token", token)
}
