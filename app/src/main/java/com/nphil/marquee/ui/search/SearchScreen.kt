package com.nphil.marquee.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.R
import com.nphil.marquee.browse.BrowseEnvironment
import com.nphil.marquee.browse.BrowsePlace
import com.nphil.marquee.browse.SearchModel
import com.nphil.marquee.browse.SearchScope
import com.nphil.marquee.browse.SearchUi
import com.nphil.marquee.container
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexHub
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.core.kindLine
import com.nphil.marquee.core.posterPath
import com.nphil.marquee.core.progress
import com.nphil.marquee.core.spokenSummary
import com.nphil.marquee.ui.LocalNavigator
import com.nphil.marquee.ui.browse.ItemPoster
import com.nphil.marquee.ui.browse.TitleMenuBox
import com.nphil.marquee.ui.browse.rememberTitleMenu
import com.nphil.marquee.ui.browse.PosterGridMetrics
import com.nphil.marquee.ui.browse.RowsSkeleton
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.EpisodeCard
import com.nphil.marquee.ui.components.PlexArt
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.SectionHeader
import com.nphil.marquee.ui.components.TextAction
import com.nphil.marquee.ui.discover.DiscoverPoster
import com.nphil.marquee.ui.requests.TmdbArt
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.components.BrowseList
import com.nphil.marquee.ui.components.BrowseScaffold
import com.nphil.marquee.ui.theme.lucent
import kotlinx.coroutines.flow.drop

/**
 * Search (DESIGN §8.2), in the place of the page it was opened on: the kinds of title to cover, then the server's groups
 * for what is typed and, with Seerr, the titles that can be downloaded. From the page of one [kind] it starts on that
 * kind. With nothing typed it lists the profile's recent searches, which a submitted search or an opened result adds to.
 * A recent search swipes away.
 */
@Composable
fun SearchScreen(env: BrowseEnvironment, place: BrowsePlace, onBack: () -> Unit, modifier: Modifier = Modifier, kind: SeerrKind? = null) {
	val container = LocalContext.current.container
	val model: SearchModel = viewModel(key = "search:${place.key}:$kind") {
		SearchModel(
			env,
			place,
			SearchScope.of(kind),
			more = { text, each -> if (container.seerr.enabled.value) container.discover.moreMatching(text, each, page = 1).titles else emptyList() },
			requested = container.seerr.requestsSent.drop(1),
		)
	}
	val ui by model.ui.collectAsStateWithLifecycle()
	val navigator = LocalNavigator.current
	BrowseScaffold(
		modifier = modifier,
		topBar = {
			SearchTopBar(
				text = ui.query,
				placeholder = "Movies, shows and episodes",
				onText = model::type,
				onBack = onBack,
				onSubmit = { model.keep(ui.query) },
			)
		},
	) { padding ->
		Column(Modifier.padding(padding).fillMaxSize()) {
			ScopeChips(ui.scope, model::choose)
			val query = ui.query.trim()
			val results = ui.results
			when {
				query.isEmpty() -> Recents(ui.recents, onPick = model::type, onForget = model::forget, onClear = model::clearRecents)
				results.value == null && results.failure != null && ui.more.isEmpty() -> Centered {
					EmptyState(R.drawable.ic_search, "Couldn't search", "Check the connection and try again.") {
						RetryButton("Try again", model::retry)
					}
				}
				results.value == null && results.failure == null -> RowsSkeleton(Modifier.padding(top = Space.s3))
				else -> Results(ui) { item ->
					model.keep(ui.query)
					navigator?.openItem(item.ratingKey)
				}
			}
		}
	}
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ScopeChips(selected: SearchScope, onSelect: (SearchScope) -> Unit) {
	Row(
		Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.inset, vertical = Space.s2),
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		for (scope in SearchScope.entries) {
			FilterChip(selected = scope == selected, onClick = { onSelect(scope) }, label = { Text(scope.label) })
		}
	}
}

@Composable
private fun Recents(recents: List<String>, onPick: (String) -> Unit, onForget: (String) -> Unit, onClear: () -> Unit) {
	if (recents.isEmpty()) {
		Centered { EmptyState(R.drawable.ic_search, "Search your library", "Find movies, shows and episodes.") }
		return
	}
	BrowseList(Modifier.fillMaxSize()) {
		item(key = "header") {
			Row(Modifier.fillMaxWidth().padding(start = Space.inset, end = Space.s2), verticalAlignment = Alignment.CenterVertically) {
				Text("Recent Searches", style = MaterialTheme.typography.titleMedium, color = lucent.ink, modifier = Modifier.weight(1f))
				TextAction("Clear", onClear)
			}
		}
		items(recents, key = { it }) { search ->
			RecentRow(search, onPick = { onPick(search) }, onForget = { onForget(search) }, modifier = Modifier.animateItem())
		}
	}
}

/** One recent search: a tap searches for it, a swipe toward the start takes it off the list (TalkBack gets a "Remove" action). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecentRow(search: String, onPick: () -> Unit, onForget: () -> Unit, modifier: Modifier = Modifier) {
	val state = rememberSwipeToDismissBoxState(
		confirmValueChange = { target -> (target == SwipeToDismissBoxValue.EndToStart).also { if (it) onForget() } },
	)
	SwipeToDismissBox(
		state = state,
		backgroundContent = {
			Box(Modifier.fillMaxSize().background(lucent.danger).padding(end = Space.inset), contentAlignment = Alignment.CenterEnd) {
				Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = lucent.canvas)
			}
		},
		modifier = modifier.semantics { customActions = listOf(CustomAccessibilityAction("Remove $search") { onForget(); true }) },
		enableDismissFromStartToEnd = false,
	) {
		Row(
			Modifier.fillMaxWidth().background(lucent.canvas).heightIn(min = Size.rowMin)
				.clickable(onClickLabel = "Search for $search", onClick = onPick).padding(horizontal = Space.inset),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = lucent.ink3)
			Text(
				search,
				style = MaterialTheme.typography.bodyLarge,
				color = lucent.ink,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f).padding(start = Space.s3),
			)
		}
	}
}

@Composable
private fun Results(ui: SearchUi, onOpen: (PlexItem) -> Unit) {
	val groups = ui.groups
	val more = remember(ui.toDownload, ui.scope) { ui.more }
	if (groups.isEmpty() && more.isEmpty()) {
		Centered { EmptyState(R.drawable.ic_search, "No results for “${ui.query.trim()}”", "Check the spelling or try a different search.") }
		return
	}
	BoxWithConstraints(Modifier.fillMaxSize()) {
		if (maxWidth < WideResultsMin) {
			ResultList(groups, more, onOpen)
		} else {
			ResultGrids(groups, more, maxWidth - Space.inset * 2, onOpen)
		}
	}
}

/** The width from which results fill the screen in grids, as Library's posters do; narrower, they stay a list. */
private val WideResultsMin = 600.dp

/** The least width of an episode card in the grid: wide enough for a 16:9 still and a two-line title. */
private val EpisodeCardMin = 280.dp

@Composable
private fun ResultList(groups: List<PlexHub>, more: List<SeerrTitle>, onOpen: (PlexItem) -> Unit) {
	BrowseList(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.s6)) {
		groups.forEachIndexed { index, hub ->
			item(key = "hub:$index") {
				Text(
					hub.title,
					style = MaterialTheme.typography.titleMedium,
					color = lucent.ink,
					modifier = Modifier.padding(horizontal = Space.inset, vertical = Space.s2),
				)
			}
			items(hub.items, key = { "$index/${it.ratingKey}" }) { item -> ResultRow(item) { onOpen(item) } }
		}
		if (more.isNotEmpty()) {
			item(key = "more") {
				Text(
					MORE,
					style = MaterialTheme.typography.titleMedium,
					color = lucent.ink,
					modifier = Modifier.padding(horizontal = Space.inset, vertical = Space.s2),
				)
			}
			items(more, key = { "more/${it.id}" }) { title -> MoreRow(title) }
		}
	}
}

/** One line of the wide results: a header across the width, or one row of a group's grid of posters or episode cards. */
private sealed interface ResultEntry {
	val key: String

	data class Header(override val key: String, val title: String) : ResultEntry
	data class Posters(override val key: String, val items: List<PlexItem>) : ResultEntry
	data class Episodes(override val key: String, val items: List<PlexItem>) : ResultEntry
	data class More(override val key: String, val titles: List<SeerrTitle>) : ResultEntry
}

/** The groups as header and grid-row entries: titles as posters, episodes as cards, each in as many columns as fit. */
private fun resultEntries(groups: List<PlexHub>, more: List<SeerrTitle>, posterColumns: Int, episodeColumns: Int): List<ResultEntry> = buildList {
	groups.forEachIndexed { index, hub ->
		add(ResultEntry.Header("hub:$index", hub.title))
		val (episodes, titles) = hub.items.partition { it.type == MediaType.Episode }
		titles.chunked(posterColumns).forEach { row -> add(ResultEntry.Posters("p:$index/${row.first().ratingKey}", row)) }
		episodes.chunked(episodeColumns).forEach { row -> add(ResultEntry.Episodes("e:$index/${row.first().ratingKey}", row)) }
	}
	if (more.isNotEmpty()) add(ResultEntry.Header("more", MORE))
	more.chunked(posterColumns).forEach { row -> add(ResultEntry.More("m:${row.first().id}", row)) }
}

/**
 * The results on a wide screen, like Library's grid: each group's titles as posters and its episodes as cards, filling
 * [width], under headers that span it. Rows of a grid are the list's items, so only the rows on screen are composed.
 */
@Composable
private fun ResultGrids(groups: List<PlexHub>, more: List<SeerrTitle>, width: Dp, onOpen: (PlexItem) -> Unit) {
	val fontScale = LocalDensity.current.fontScale
	val posters = PosterGridMetrics.of(width, fontScale)
	val cards = PosterGridMetrics.of(width, fontScale, minCell = EpisodeCardMin)
	val entries = remember(groups, more, posters.columns, cards.columns) { resultEntries(groups, more, posters.columns, cards.columns) }
	BrowseList(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = Space.s1, bottom = Space.s7)) {
		items(entries, key = { it.key }, contentType = { it::class }) { entry ->
			when (entry) {
				is ResultEntry.Header -> SectionHeader(entry.title)
				is ResultEntry.Posters -> GridRow(posters.gutter) {
					for (item in entry.items) {
						ItemPoster(item, posters.cellWidth, onClick = { onOpen(item) })
					}
				}
				is ResultEntry.More -> GridRow(posters.gutter) {
					for (title in entry.titles) DiscoverPoster(title, posters.cellWidth)
				}
				is ResultEntry.Episodes -> GridRow(cards.gutter) {
					for (item in entry.items) {
						TitleMenuBox(item, rememberTitleMenu(item)) { onLongClick, label ->
							EpisodeCard(
								title = item.title,
								artPath = item.thumb ?: item.art ?: item.grandparentArt,
								width = cards.cellWidth,
								line = item.kindLine,
								progress = item.progress,
								description = item.spokenSummary,
								onClick = { onOpen(item) },
								onLongClick = onLongClick,
								onLongClickLabel = label,
								opens = item.ratingKey,
							)
						}
					}
				}
			}
		}
	}
}

@Composable
private fun GridRow(gutter: Dp, content: @Composable () -> Unit) {
	Row(
		Modifier.fillMaxWidth().padding(start = Space.inset, end = Space.inset, bottom = Space.s5),
		horizontalArrangement = Arrangement.spacedBy(gutter),
		verticalAlignment = Alignment.Top,
	) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(item: PlexItem, onClick: () -> Unit) {
	TitleMenuBox(item, rememberTitleMenu(item)) { onLongClick, label ->
	Row(
		Modifier.fillMaxWidth()
			.combinedClickable(onClickLabel = "Open ${item.title}", onLongClickLabel = label, onLongClick = onLongClick, onClick = onClick)
			.padding(horizontal = Space.inset, vertical = Space.s2),
		verticalAlignment = Alignment.CenterVertically,
	) {
		PlexArt(item.posterPath, 56.dp, 84.dp, Modifier.clip(RoundedCornerShape(Radius.control)))
		Column(Modifier.weight(1f).padding(start = Space.s3)) {
			Text(item.title, style = MaterialTheme.typography.titleMedium, color = lucent.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(item.kindLine, style = MaterialTheme.typography.bodySmall, color = lucent.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
	}
}

private const val MORE = "More to download"

/** A title to download among the results of a phone. */
@Composable
private fun MoreRow(title: SeerrTitle) {
	val navigator = LocalNavigator.current
	Row(
		Modifier.fillMaxWidth()
			.clickable(onClickLabel = "Open ${title.name}") { navigator?.openDiscover(title.kind, title.tmdbId, title.name, title.year) }
			.padding(horizontal = Space.inset, vertical = Space.s2),
		verticalAlignment = Alignment.CenterVertically,
	) {
		TmdbArt(title.posterPath, 56.dp, 84.dp, Modifier.clip(RoundedCornerShape(Radius.control)))
		Column(Modifier.weight(1f).padding(start = Space.s3)) {
			Text(title.name, style = MaterialTheme.typography.titleMedium, color = lucent.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Text(
				listOfNotNull(if (title.kind == SeerrKind.Movie) "Movie" else "TV show", title.year?.toString(), title.badge?.title).joinToString(" · "),
				style = MaterialTheme.typography.bodySmall,
				color = lucent.ink2,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}
