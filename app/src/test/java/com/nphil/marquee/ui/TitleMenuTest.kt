package com.nphil.marquee.ui

import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.ui.browse.MenuAction
import com.nphil.marquee.ui.browse.TitleMenu
import com.nphil.marquee.ui.browse.titleMenuActions
import org.junit.Assert.assertEquals
import org.junit.Test

class TitleMenuTest {
	private val menu = TitleMenu(goTo = {}, mark = {})

	private fun labels(item: PlexItem, menu: TitleMenu = this.menu) = titleMenuActions(item, menu).map { it.label }

	@Test
	fun episodeGoesToItsSeasonAndShow() {
		val episode = PlexItem(ratingKey = "e", type = MediaType.Episode, parentRatingKey = "s", grandparentRatingKey = "h")
		assertEquals(listOf("Go to Episode", "Go to Season", "Go to Show", "Mark Watched"), labels(episode))
		assertEquals(listOf("Go to Episode", "Go to Season", "Go to Show", "Mark Unwatched"), labels(episode.copy(isWatched = true)))
	}

	@Test
	fun seasonShowAndMovieNameTheirOwnMarks() {
		assertEquals(
			listOf("Go to Season", "Go to Show", "Mark Season Watched"),
			labels(PlexItem(ratingKey = "s", type = MediaType.Season, parentRatingKey = "h")),
		)
		assertEquals(listOf("Go to Show", "Mark Show Unwatched"), labels(PlexItem(ratingKey = "h", type = MediaType.Show, isWatched = true)))
		assertEquals(listOf("Go to Movie", "Mark Watched"), labels(PlexItem(ratingKey = "m", type = MediaType.Movie)))
	}

	@Test
	fun otherTypesHaveNoMenuAndExtrasComeLast() {
		assertEquals(emptyList<String>(), labels(PlexItem(ratingKey = "c", type = MediaType.Collection)))
		val extra = MenuAction(0, "Remove from Watchlist", destructive = true) {}
		val show = PlexItem(ratingKey = "h", type = MediaType.Show)
		assertEquals(listOf("Go to Show", "Remove from Watchlist"), labels(show, TitleMenu(goTo = {}, mark = null, extras = listOf(extra))))
	}
}
