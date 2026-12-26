package com.nphil.marquee.discover

import com.nphil.marquee.core.ArrKind
import com.nphil.marquee.core.ArrLink
import com.nphil.marquee.core.DiscoverCatalogue
import com.nphil.marquee.core.DiscoverFilter
import com.nphil.marquee.core.DiscoverScan
import com.nphil.marquee.core.DiscoverSort
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.DiscoverTitle
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.Page
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrPage
import com.nphil.marquee.core.SeerrReply
import com.nphil.marquee.core.TitleScores
import com.nphil.marquee.core.discoverCatalogue
import com.nphil.marquee.core.discoverLibrary
import com.nphil.marquee.core.discoverTmdbId
import com.nphil.marquee.core.params
import com.nphil.marquee.core.putFilter
import com.nphil.marquee.core.wire
import com.nphil.marquee.data.ArrServices
import com.nphil.marquee.data.MdbListStore
import com.nphil.marquee.data.NzbGetStore
import com.nphil.marquee.seerr.Seerr
import com.nphil.marquee.session.AppSession
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Finding titles, in the library and through Seerr: what Refine, Moods, Discover and the title page read. A call names
 * only the services that are switched on, so nothing is asked of one that is off.
 */
internal class Discover(
	private val core: MarqueeCore,
	private val session: AppSession,
	private val seerr: Seerr,
	private val mdblist: MdbListStore,
	private val nzbget: NzbGetStore,
	private val arr: ArrServices,
) : DiscoverReads {
	private var kept: Pair<Pair<Boolean, Boolean>, DiscoverCatalogue>? = null

	/** Moods, themes and Refine's choices for the services that are on. Core makes them; nothing is asked. */
	suspend fun catalogue(): DiscoverCatalogue {
		val services = seerr.enabled.value to (mdblist.active() != null)
		kept?.let { (made, catalogue) -> if (made == services) return catalogue }
		return core.discoverCatalogue(services.first, services.second).also { kept = services to it }
	}

	/** Themes named like [text]: Core's own first, then TMDB's. */
	suspend fun themes(text: String): List<DiscoverTheme> = ask("themes") { put("text", text) }

	override suspend fun library(
		section: String, filter: DiscoverFilter, genre: String?, order: LibraryOrder, start: Int, size: Int,
	): Page<PlexItem> = session.onServer { server, remembered ->
		core.discoverLibrary(server, remembered, section, filter, genre, order.sort, order.reversed, start, size)
	}

	override suspend fun page(filter: DiscoverFilter, sort: DiscoverSort, page: Int): SeerrPage = ask("page", scores = true, history = true) {
		putFilter(filter)
		put("sort", sort.wire)
		put("page", page)
	}

	override suspend fun more(filter: DiscoverFilter, sort: DiscoverSort, page: Int): SeerrPage = ask("more", scores = true, history = true) {
		putFilter(filter)
		put("sort", sort.wire)
		put("page", page)
	}

	override suspend fun trending(page: Int, realFilmsOnly: Boolean): SeerrPage = ask("trending", history = true) {
		put("page", page)
		put("realFilmsOnly", realFilmsOnly)
	}

	override suspend fun scan(filter: DiscoverFilter, sort: DiscoverSort, section: String?, first: Int, last: Int): DiscoverScan =
		session.onServer { server, remembered ->
			ask("scan", scores = true, history = true) {
				core.serverParams(server, remembered).forEach { (name, value) -> put(name, value) }
				putFilter(filter)
				put("sort", sort.wire)
				if (section != null) put("section", section)
				put("first", first)
				put("last", last)
			}
		}

	/** Titles of [kind] that match [text] and that Plex does not have. */
	suspend fun moreMatching(text: String, kind: SeerrKind, page: Int): SeerrPage = ask("moreMatching", history = true) {
		put("text", text)
		put("kind", kind.wire)
		put("page", page)
	}

	/** Whether [scores] answers a whole list with one call. Without MDBList Seerr is asked for one title at a time. */
	suspend fun scoresTogether(): Boolean = mdblist.active() != null

	suspend fun scores(kind: SeerrKind, tmdbIds: List<Int>): List<TitleScores> = ask("scores", scores = true) {
		put("kind", kind.wire)
		put("tmdbIDs", JsonArray(tmdbIds.map(::JsonPrimitive)))
	}

	suspend fun title(kind: SeerrKind, tmdbId: Int): DiscoverTitle = ask("title", scores = true) {
		put("kind", kind.wire)
		put("tmdbID", tmdbId)
		put("pulsarr", seerr.config.value.pulsarr)
		session.state.value.server?.clientIdentifier?.let { put("serverID", it) }
	}

	/** Where each title's request stands, by Seerr and whichever of Radarr, Sonarr and NZBGet are set up. */
	suspend fun status(subjects: List<RequestSubject>): List<RequestReport> = behind("status", subjects)

	/** Drops a copy that cannot be finished, for Radarr or Sonarr to look for another. */
	suspend fun anotherCopy(subject: RequestSubject) {
		behind<JsonObject>("anotherCopy", listOf(subject))
	}

	/** One call about [subjects] through Seerr and the apps behind it. */
	private suspend inline fun <reified T> behind(name: String, subjects: List<RequestSubject>): T {
		val radarr = arr.link(ArrKind.Radarr)
		val sonarr = arr.link(ArrKind.Sonarr)
		val speeds = nzbget.active()
		return ask(name) {
			putJsonArray("subjects") {
				subjects.forEach { subject ->
					addJsonObject {
						put("kind", subject.kind.wire)
						put("tmdbID", subject.tmdbId)
					}
				}
			}
			if (radarr != null) putArr("radarr", radarr)
			if (sonarr != null) putArr("sonarr", sonarr)
			if (speeds != null) put("nzbget", speeds.params())
		}
	}

	/** The TMDB id behind a library title, or null when Plex knows none. */
	suspend fun tmdbId(ratingKey: String): Int? =
		session.onServer { server, remembered -> core.discoverTmdbId(server, remembered, ratingKey) }

	private fun JsonObjectBuilder.putArr(name: String, link: ArrLink) = putJsonObject(name) {
		put("address", link.address)
		put("key", link.apiKey)
	}

	/**
	 * One call through Seerr. [scores] lets it use MDBList when that is on; [history] marks films the profile watched
	 * on any server.
	 */
	private suspend inline fun <reified T> ask(
		name: String, scores: Boolean = false, history: Boolean = false, noinline extra: JsonObjectBuilder.() -> Unit,
	): T {
		val list = if (scores) mdblist.active() else null
		val profile = if (history) session.state.value.user?.uuid else null
		val token = session.accountToken
		return seerr.call(name) { link ->
			core.call<SeerrReply<T>>("discover.$name", buildJsonObject {
				put("seerr", link.params())
				if (list != null) put("mdblist", list.params())
				if (profile != null && token != null) {
					putJsonObject("history") {
						put("profile", profile)
						put("token", token)
					}
				}
				extra()
			})
		}
	}
}
