package com.nphil.marquee.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The performer page's bridge calls (bridge/Sources/MarqueeBridge/PersonCalls.swift). Core finds the person, their
// titles and their photos and words every line; these types carry its answers.

/** Whoever was tapped: a cast member of a title, or a face M-Ray knows. Saved with the page's place in the back stack. */
@Serializable
internal data class PersonSubject(
	val name: String,
	/** The picture already on screen: a path on the server or a web address. */
	val portrait: String? = null,
	@SerialName("tmdbID") val tmdbId: Int? = null,
	@SerialName("plexPersonID") val plexPersonId: String? = null,
	val character: String? = null,
	/** The title whose cast listed the person, by which Core tells two people of one name apart. */
	val title: PlexItem? = null,
) {
	companion object {
		fun of(role: PlexRole, item: PlexItem) = PersonSubject(role.name, role.thumb, plexPersonId = role.id, character = role.character, title = item.asPlace())

		fun of(person: MRayPerson, item: PlexItem?) = PersonSubject(
			person.name, person.photo.ifEmpty { null }, person.tmdbId, person.personId, person.character, item?.asPlace(),
		)

		/** Only what names the title: the whole item would be saved with the back stack. */
		private fun PlexItem.asPlace() = PlexItem(
			ratingKey = ratingKey, type = type, title = title, parentRatingKey = parentRatingKey, grandparentRatingKey = grandparentRatingKey,
		)
	}
}

@Serializable
internal data class PersonPhoto(
	val id: String,
	val thumb: String,
	val large: String,
	val width: Double? = null,
	val height: Double? = null,
	/** Where the face is, from 0 to 1 of the photo. */
	val face: MRayRect? = null,
	val event: String? = null,
	val date: String? = null,
	val credit: String? = null,
	/** The photo's own page, on Wikimedia Commons. */
	val page: String? = null,
	/** The year, on the first photo of each run taken in one year. */
	val year: String? = null,
)

/** A performer page as Core has it so far; [revision] counts its changes. */
@Serializable
internal data class PersonPage(
	val revision: Int = 0,
	val name: String,
	val portrait: String? = null,
	@SerialName("tmdbID") val tmdbId: Int? = null,
	val facts: List<String> = emptyList(),
	val biography: List<String> = emptyList(),
	val library: List<PlexItem> = emptyList(),
	val others: List<SeerrTitle> = emptyList(),
	val isLoading: Boolean = false,
	val libraryFailed: Boolean = false,
	val photos: List<PersonPhoto> = emptyList(),
	val isBuilding: Boolean = false,
	val biographySource: String = "",
	val libraryHeading: String = "",
	val otherHeading: String = "",
)

@Serializable
private data class OpenedPerson(val id: String)

/** Opens a page for [subject] and answers with its number. [seerr] is null while Requests is off. */
internal suspend fun MarqueeCore.personOpen(server: PlexServer, remembered: String?, subject: PersonSubject, seerr: SeerrLink?): String =
	call<OpenedPerson>("person.open", serverParams(server, remembered) {
		put("subject", buildJsonObject {
			put("name", subject.name)
			subject.portrait?.let { put("portrait", it) }
			subject.tmdbId?.let { put("tmdbID", it) }
			subject.plexPersonId?.let { put("plexPersonID", it) }
			subject.character?.let { put("character", it) }
			subject.title?.let { put("title", identity(it)) }
		})
		if (seerr != null) put("seerr", seerr.params())
	}).id

/** The first state after the one numbered [seen]. Core answers only when there is one. */
internal suspend fun MarqueeCore.personNext(id: String, seen: Int): PersonPage =
	call("person.next", buildJsonObject { put("id", id); put("seen", seen) })

/** While the gallery is open Core holds back a changed list of photos. */
internal suspend fun MarqueeCore.personGallery(id: String, open: Boolean) {
	call<JsonObject>("person.gallery", buildJsonObject { put("id", id); put("open", open) })
}

internal suspend fun MarqueeCore.personReload(id: String) {
	call<JsonObject>("person.reload", buildJsonObject { put("id", id) })
}

/** Ends the page and everything it is still asking for. */
internal suspend fun MarqueeCore.personClose(id: String) {
	call<JsonObject>("person.close", buildJsonObject { put("id", id) })
}
