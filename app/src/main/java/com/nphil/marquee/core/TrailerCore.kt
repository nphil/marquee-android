package com.nphil.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

// The trailer bridge calls (bridge/Sources/MarqueeBridge/TrailerCalls.swift). Which source comes first, how long each is
// waited for and what is remembered are Core's `TrailerFinder`.

/** The viewer's Yattee server and the login for it. The login goes only to that address and never into a log. */
@Serializable
internal data class YatteeLink(val address: String, val username: String, val password: String) {
	override fun toString() = "YatteeLink"
}

/**
 * The normalised address, or why it cannot be used: [problem] is `scheme`, `host`, `plaintext`, `username` or `password`,
 * and [message] says it as a sentence.
 */
@Serializable
internal data class YatteeAddress(val address: String? = null, val problem: String? = null, val message: String? = null)

/** Why the server cannot be used, as a sentence; null when it can. */
@Serializable
internal data class YatteeCheck(val problem: String? = null)

/** Core's words for YouTube trailers, the same in every app. */
@Serializable
internal data class YatteeWords(val name: String, val row: String, val checking: String, val connected: String, val note: String)

/** What a trailer is looked up by: a title on the server or the Watchlist has a [guid], one in Requests a [tmdbId]. */
@Serializable
data class TrailerTitle(
	val kind: SeerrKind,
	val name: String,
	val year: Int? = null,
	val guid: String? = null,
	@SerialName("tmdbID") val tmdbId: Int? = null,
) {
	companion object {
		/** Null for a title that is not a movie or a show: a season or an episode plays no trailer. */
		fun of(item: PlexItem): TrailerTitle? = when (item.type) {
			MediaType.Movie -> TrailerTitle(SeerrKind.Movie, item.title, item.year, item.guid)
			MediaType.Show -> TrailerTitle(SeerrKind.Tv, item.title, item.year, item.guid)
			else -> null
		}
	}
}

/** A video TMDB lists for a title. */
@Serializable
data class TrailerVideo(@SerialName("youTubeID") val youTubeId: String, val name: String, val isTeaser: Boolean = false)

@Serializable
internal enum class TrailerSource {
	@SerialName("library") Library,
	@SerialName("plex") Plex,
	@SerialName("youtube") YouTube,
}

/** What to play next, nothing when [source] is null. An online trailer has its [video] and maybe its sound apart in [audio]. */
@Serializable
internal data class TrailerPick(val source: TrailerSource? = null, val video: String? = null, val audio: String? = null) {
	/** The addresses are signed, so they stay out of logs. */
	override fun toString() = "TrailerPick($source)"
}

/** The server's item the videos TMDB lists are asked of Seerr for. */
internal class TrailerItemRef(val server: PlexServer, val remembered: String?, val ratingKey: String)

internal suspend fun MarqueeCore.yatteeWords(): YatteeWords = call("trailers.words", buildJsonObject {})

/** Checks what was typed. Nothing is asked of the server. */
internal suspend fun MarqueeCore.yatteeAddress(address: String, username: String, password: String): YatteeAddress =
	call("trailers.address", buildJsonObject { putLink(YatteeLink(address, username, password)) })

/** Hands Core the saved settings. Nothing is sent. */
internal suspend fun MarqueeCore.yatteeApply(on: Boolean, link: YatteeLink?) {
	call<JsonElement>("trailers.apply", buildJsonObject {
		put("isOn", on)
		putLink(link ?: YatteeLink("", "", ""))
	})
}

/** Whether the applied server answers and takes the login. */
internal suspend fun MarqueeCore.yatteeCheck(): YatteeCheck = call("trailers.check", buildJsonObject {})

/** Asks Plex ahead of the page's own details. */
internal suspend fun MarqueeCore.trailerPrepare(title: TrailerTitle, token: String?) {
	call<JsonElement>("trailers.prepare", buildJsonObject { putTitle(title, token) })
}

/** The next source to play. [videos] are what TMDB lists; [item] has them asked of [seerr] when YouTube's turn comes. */
internal suspend fun MarqueeCore.trailerNext(
	title: TrailerTitle, token: String?, library: Boolean, videos: List<TrailerVideo>, item: TrailerItemRef?, seerr: SeerrLink?,
): SeerrReply<TrailerPick> = call("trailers.next", buildJsonObject {
	putTitle(title, token)
	put("library", library)
	put("videos", CoreJson.encodeToJsonElement(videos))
	if (item != null && seerr != null) {
		put("item", buildJsonObject {
			put("ratingKey", item.ratingKey)
			put("server", serverParams(item.server, item.remembered))
		})
		put("seerr", seerr.params())
	}
})

/** Leaves [source] out for [title] for a while: it showed no picture. */
internal suspend fun MarqueeCore.trailerDrop(title: TrailerTitle, source: TrailerSource) {
	call<JsonElement>("trailers.drop", buildJsonObject {
		putTitle(title, null)
		put("source", CoreJson.encodeToJsonElement(source))
	})
}

private fun JsonObjectBuilder.putTitle(title: TrailerTitle, token: String?) {
	put("title", CoreJson.encodeToJsonElement(title))
	token?.let { put("token", it) }
}

private fun JsonObjectBuilder.putLink(link: YatteeLink) {
	put("address", link.address)
	put("username", link.username)
	put("password", link.password)
}
