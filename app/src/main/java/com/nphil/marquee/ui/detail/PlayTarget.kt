package com.nphil.marquee.ui.detail

import com.nphil.marquee.core.ItemText
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.episodeCode
import com.nphil.marquee.core.minutesLeft
import com.nphil.marquee.core.progress

/** The share of a title after which the server plays it from the start instead of resuming. */
private const val RESUME_LIMIT = 0.95f

/** Partway in, and short of the end: Play resumes it. */
internal val PlexItem.isResumable: Boolean get() = progress?.let { it < RESUME_LIMIT } == true

/**
 * What the Play button plays on [page]: a film or an episode plays itself, a show the episode up next, a season its
 * first one to watch. Null where nothing plays yet, such as a season whose episodes are still loading.
 */
internal fun playTarget(page: PlexItem, state: DetailState): PlexItem? = when (page.type) {
	MediaType.Movie, MediaType.Episode -> page
	MediaType.Show -> page.onDeck ?: state.episodes?.let(::toWatch)
	MediaType.Season -> state.episodes?.let(::toWatch)
	else -> null
}

private fun toWatch(episodes: List<PlexItem>): PlexItem? =
	episodes.firstOrNull { it.isResumable } ?: episodes.firstOrNull { !it.isWatched } ?: episodes.firstOrNull()

/** The Play button's word. */
internal fun playLabel(target: PlexItem): String = if (target.isResumable) "Resume" else "Play"

/** What the button is about, under it: "42 min left" of a film or an episode, "S2 · E5 · 42 min left" of a show or a season. */
internal fun playLine(target: PlexItem, page: PlexItem): String? {
	val left = target.minutesLeft?.takeIf { target.isResumable }?.let(ItemText::left)
	val episode = target.episodeCode.takeIf { page.type != MediaType.Movie && page.type != MediaType.Episode }
	return listOfNotNull(episode, left).joinToString(" · ").ifEmpty { null }
}
