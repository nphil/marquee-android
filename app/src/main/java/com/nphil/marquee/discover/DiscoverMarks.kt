package com.nphil.marquee.discover

import androidx.compose.runtime.Immutable
import com.nphil.marquee.core.CoreJson
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A title the profile said something about in Discover. */
@Immutable
@Serializable
data class DiscoverMark(
	val kind: SeerrKind,
	@SerialName("tmdbID") val tmdbId: Int,
	val name: String,
	val year: Int? = null,
	val reason: Reason,
	/** Seconds since 1970. */
	val date: Double,
) {
	@Serializable
	enum class Reason {
		@SerialName("notInterested")
		NotInterested,

		@SerialName("watched")
		Watched,
	}
}

/** One profile's marks, newest first. */
@Immutable
@Serializable
data class DiscoverMarks(val marks: List<DiscoverMark> = emptyList()) {
	private val dismissed: Set<String> by lazy { ids(DiscoverMark.Reason.NotInterested) }
	private val watched: Set<String> by lazy { ids(DiscoverMark.Reason.Watched) }

	private fun ids(reason: DiscoverMark.Reason) = marks.filter { it.reason == reason }.mapTo(HashSet()) { it.id }

	/** Whether a list leaves [title] out: always when it is not of interest, and a watched film while [hideWatched]. */
	fun hides(title: SeerrTitle, hideWatched: Boolean): Boolean =
		title.id in dismissed || (hideWatched && (title.watched == true || title.id in watched))

	fun adding(mark: DiscoverMark) = DiscoverMarks((listOf(mark) + marks.filter { it.id != mark.id }).take(LIMIT))

	fun removing(id: String) = DiscoverMarks(marks.filter { it.id != id })

	fun encode(): String = CoreJson.encodeToString(serializer(), this)

	companion object {
		/** A list hides what was marked last; older marks give way so the setting stays small. */
		const val LIMIT = 500

		fun decode(text: String?): DiscoverMarks =
			text?.let { runCatching { CoreJson.decodeFromString(serializer(), it) }.getOrNull() } ?: DiscoverMarks()
	}
}

/** As [SeerrTitle.id]. */
val DiscoverMark.id: String get() = "${if (kind == SeerrKind.Movie) "movie" else "tv"}/$tmdbId"

/** Where the marks are kept. */
interface MarkStore {
	fun discoverMarks(profile: String): Flow<String?>

	/** Changes the kept text in one step, so two marks at once are both kept. */
	suspend fun updateDiscoverMarks(profile: String, change: (String?) -> String?)
}

/** The marks of the profile in use. Not interested and Watched hide a title in every Discover list until undone. */
@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverFeedback(private val store: MarkStore, private val profile: StateFlow<String?>, scope: CoroutineScope) {
	val marks: StateFlow<DiscoverMarks> = profile.flatMapLatest { id ->
		if (id == null) flowOf(DiscoverMarks()) else store.discoverMarks(id).map(DiscoverMarks::decode)
	}.stateIn(scope, SharingStarted.Eagerly, DiscoverMarks())

	suspend fun mark(title: SeerrTitle, reason: DiscoverMark.Reason) = change {
		it.adding(DiscoverMark(title.kind, title.tmdbId, title.name, title.year, reason, System.currentTimeMillis() / 1000.0))
	}

	suspend fun undo(title: SeerrTitle) = change { it.removing(title.id) }

	private suspend fun change(edit: (DiscoverMarks) -> DiscoverMarks) {
		val id = profile.value ?: return
		withContext(NonCancellable) { store.updateDiscoverMarks(id) { edit(DiscoverMarks.decode(it)).encode() } }
	}
}
