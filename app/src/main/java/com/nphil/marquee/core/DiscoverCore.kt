package com.nphil.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The calls of bridge/Sources/MarqueeBridge/DiscoverCalls.swift that ask Plex or one service of their own. The ones
// that go through Seerr are [com.nphil.marquee.discover.Discover]'s.

/** Moods, themes and Refine's choices. Nothing is asked of any service. */
internal suspend fun MarqueeCore.discoverCatalogue(seerr: Boolean, mdblist: Boolean): DiscoverCatalogue = call(
	"discover.catalogue",
	buildJsonObject {
		put("seerr", seerr)
		put("mdblist", mdblist)
	},
)

/** One page of a library narrowed by a choice; [genre] is one the library alone names. */
internal suspend fun MarqueeCore.discoverLibrary(
	server: PlexServer, remembered: String?, section: String, filter: DiscoverFilter, genre: String?,
	sort: SectionQuery.Sort, reversed: Boolean, start: Int, size: Int,
): Page<PlexItem> = call(
	"discover.library",
	serverParams(server, remembered) {
		put("section", section)
		putFilter(filter)
		if (genre != null) put("genre", genre)
		put("sort", sort.raw)
		put("reversed", reversed)
		put("start", start)
		put("size", size)
	},
)

/** The TMDB id of a library title, or null when Plex knows none. */
internal suspend fun MarqueeCore.discoverTmdbId(server: PlexServer, remembered: String?, ratingKey: String): Int? =
	call<TmdbIdentity>("discover.tmdb", serverParams(server, remembered) { put("ratingKey", ratingKey) }).tmdbId

@Serializable
internal class TmdbIdentity(@SerialName("tmdbID") val tmdbId: Int? = null)

internal fun JsonObjectBuilder.putFilter(filter: DiscoverFilter) {
	put("filter", CoreJson.encodeToJsonElement(DiscoverFilter.serializer(), filter))
}

internal suspend fun MarqueeCore.nzbgetAddress(link: NzbGetLink): ServiceCheck = call("nzbget.address", link.params())

internal suspend fun MarqueeCore.nzbgetStatus(link: NzbGetLink): ServiceCheck = call("nzbget.status", link.params())

internal fun NzbGetLink.params() = buildJsonObject {
	put("address", address)
	if (username.isNotEmpty()) put("username", username)
	if (password.isNotEmpty()) put("password", password)
}

/** The key MDBList is asked with, and where Core keeps its answers. */
internal class MdbListLink(val key: String, val userAgent: String, val cache: String) {
	fun params() = buildJsonObject {
		put("key", key)
		put("userAgent", userAgent)
		put("cache", cache)
	}
}

internal suspend fun MarqueeCore.mdblistAccount(link: MdbListLink): MdbListAccount = call("mdblist.account", link.params())

/** Drops the scores kept on this device. */
internal suspend fun MarqueeCore.mdblistForget(link: MdbListLink) {
	call<JsonObject>("mdblist.forget", link.params())
}
