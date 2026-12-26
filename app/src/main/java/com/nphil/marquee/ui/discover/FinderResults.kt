package com.nphil.marquee.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.R
import com.nphil.marquee.browse.ItemActions
import com.nphil.marquee.browse.markedWatched
import com.nphil.marquee.container
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.discover.DiscoverFound
import com.nphil.marquee.discover.FinderModel
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.ui.LocalNavigator
import com.nphil.marquee.ui.browse.GridSkeleton
import com.nphil.marquee.ui.browse.ItemPoster
import com.nphil.marquee.ui.browse.PosterGridMetrics
import com.nphil.marquee.ui.browse.rememberTitleMenu
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.TextAction
import com.nphil.marquee.ui.components.TrackScroll
import com.nphil.marquee.ui.components.pageScroll
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** How many rows of owned titles show before "Show all", while there are titles to download below them. */
private const val OWNED_ROWS = 4

/**
 * What Refine and Moods found: the owned titles first, then the ones to download. A choice changes the list in place;
 * the titles before it stay until the new ones are in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FinderResults(finder: FinderModel, modifier: Modifier = Modifier, state: LazyGridState = rememberLazyGridState()) {
	val found by finder.found.collectAsStateWithLifecycle()
	val choice by finder.choice.collectAsStateWithLifecycle()
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	val sort by finder.sort.collectAsStateWithLifecycle()
	val order by finder.order.collectAsStateWithLifecycle()
	val pulling by finder.pulling.collectAsStateWithLifecycle()
	val asked = "$choice$sort$order".hashCode()
	var shown by rememberSaveable { mutableStateOf(asked) }
	var showsAll by rememberSaveable(asked) { mutableStateOf(false) }
	// A new choice starts at its first title, once that title is there.
	LaunchedEffect(asked, found.isLoading) {
		if (shown == asked || found.isLoading) return@LaunchedEffect
		shown = asked
		state.scrollToItem(0)
	}
	PullToRefreshBox(pulling, finder::refresh, modifier.fillMaxSize()) {
		BoxWithConstraints(Modifier.fillMaxSize()) {
			val metrics = PosterGridMetrics.of(maxWidth - Space.inset * 2, LocalDensity.current.fontScale)
			when {
				found.isLoading && found.owned.isEmpty() && found.more.isEmpty() ->
					GridSkeleton(metrics, Modifier.padding(start = Space.inset, top = Space.s2))
				found.isEmpty -> NothingFound(finder, choice, found)
				else -> {
					val library = finder.place != FinderPlace.Discover
					val scans = library && finder.sortsDiscover(choice, seerr) == true
					val folds = library && !showsAll && found.more.isNotEmpty() && (found.owned.size > OWNED_ROWS * metrics.columns || found.hasMoreOwned) && found.owned.size > metrics.columns
					// Titles to download follow the owned ones, so they wait until those are all listed.
					val listsMore = folds || scans || !found.hasMoreOwned
					Results(finder, found, metrics, state, library, folds, listsMore, onShowAll = { showsAll = true })
				}
			}
		}
	}
}

@Composable
private fun Results(
	finder: FinderModel,
	found: DiscoverFound,
	metrics: PosterGridMetrics,
	state: LazyGridState,
	library: Boolean,
	folds: Boolean,
	listsMore: Boolean,
	onShowAll: () -> Unit,
) {
	val navigator = LocalNavigator.current
	val owned = if (folds) found.owned.take(OWNED_ROWS * metrics.columns) else found.owned
	LazyVerticalGrid(
		columns = GridCells.Fixed(metrics.columns),
		modifier = Modifier.fillMaxSize().pageScroll(state).testTag(FinderTags.Results),
		state = state,
		contentPadding = PaddingValues(start = Space.inset, end = Space.inset, top = Space.s2, bottom = Space.s7),
		horizontalArrangement = Arrangement.spacedBy(metrics.gutter),
		verticalArrangement = Arrangement.spacedBy(Space.s5),
	) {
		if (library) {
			when {
				owned.isNotEmpty() -> {
					items(owned, key = { "owned.${it.ratingKey}" }, contentType = { "owned" }) { item ->
						OwnedPoster(finder, item, metrics.cellWidth) { navigator?.openItem(item.ratingKey) }
					}
					if (folds) {
						line("showAll") {
							Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
								FilledTonalButton(onShowAll, Modifier.heightIn(min = Size.target).testTag(FinderTags.ShowAll)) {
									Text(found.ownedCount?.let { "Show all $it" } ?: "Show all", style = MaterialTheme.typography.labelLarge)
								}
							}
						}
					}
				}
				found.libraryFailure == null && (!found.isLoading || found.ownedCount?.value == 0) -> line("none") {
					Row(Modifier.fillMaxWidth().heightIn(min = Size.target), verticalAlignment = Alignment.CenterVertically) {
						Text("Nothing in your library matches.", style = MaterialTheme.typography.bodyLarge, color = lucent.ink2, modifier = Modifier.weight(1f))
						if (found.more.isEmpty()) TextAction("Clear all", finder::clear)
					}
				}
			}
			if (found.libraryFailure != null) line("libraryFailure") { Failure("Your library didn't answer.", finder::retry) }
		}
		if (listsMore) {
			if (library && found.more.isNotEmpty()) {
				line("moreHeader") {
					Row(
						modifier = Modifier.padding(top = Space.s4).semantics(mergeDescendants = true) { heading() }.testTag(FinderTags.More),
						horizontalArrangement = Arrangement.spacedBy(Space.s2),
					) {
						Text("More to download", style = MaterialTheme.typography.headlineSmall, color = lucent.ink, modifier = Modifier.alignByBaseline())
						found.moreCount?.let {
							Text(
								"$it",
								style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
								color = lucent.ink2,
								modifier = Modifier.alignByBaseline(),
							)
						}
					}
				}
			}
			items(found.more, key = { "more.${it.id}" }, contentType = { "more" }) { title -> DiscoverPoster(title, metrics.cellWidth) }
		}
		if (found.moreFailure != null) {
			line("moreFailure") {
				if (found.more.isEmpty()) Failure("Seerr can't be reached.", finder::retry)
				else Failure("The next titles didn't load.", finder::loadMoreToDownload)
			}
		}
	}
	val nearEnd by rememberUpdatedState {
		if (listsMore && found.moreFailure == null) finder.loadMoreToDownload()
		if (!folds && !listsMore) finder.loadMoreOwned()
	}
	LaunchedEffect(state, metrics.columns) {
		snapshotFlow {
			val layout = state.layoutInfo
			val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
			layout.totalItemsCount to (last >= layout.totalItemsCount - metrics.columns * 3)
		}.collect { (_, near) -> if (near) nearEnd() }
	}
	TrackScroll("FinderResults", state, state.interactionSource)
}

private fun LazyGridScope.line(key: String, content: @Composable () -> Unit) =
	item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = "line") { content() }

/** An owned title among the results, with its scores, so it can be weighed against the ones to download. */
@Composable
private fun OwnedPoster(finder: FinderModel, item: PlexItem, width: Dp, onOpen: () -> Unit) {
	val env = LocalContext.current.container.browse
	val actions = remember(env) { ItemActions(env) }
	ItemPoster(
		item = item,
		width = width,
		onClick = onOpen,
		menu = rememberTitleMenu(item, mark = { watched -> actions.setWatched(watched, item) { finder.patch(item.markedWatched(it)) } }),
		caption = { ScoreLine(item.scores) },
	)
}

@Composable
private fun Failure(text: String, onRetry: () -> Unit) {
	Row(Modifier.fillMaxWidth().heightIn(min = Size.target), verticalAlignment = Alignment.CenterVertically) {
		Text(text, style = MaterialTheme.typography.bodyLarge, color = lucent.ink2, modifier = Modifier.weight(1f))
		TextAction("Retry", onRetry)
	}
}

/** Nothing matches: which one filter to let go, and how many titles that brings back. */
@Composable
private fun NothingFound(finder: FinderModel, choice: DiscoverChoice, found: DiscoverFound) {
	val suggestions = found.suggestions
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
		EmptyState(
			R.drawable.ic_search,
			if (choice.kind == SeerrKind.Movie) "No movies match these filters" else "No TV shows match these filters",
			if (suggestions?.isEmpty() == true) "Clear them to see everything again." else "Take one away to see more.",
		) {
			FlowRow(
				horizontalArrangement = Arrangement.spacedBy(Space.s2, Alignment.CenterHorizontally),
				itemVerticalAlignment = Alignment.CenterVertically,
				modifier = Modifier.heightIn(min = Size.target),
			) {
				for (suggestion in suggestions.orEmpty()) {
					SuggestionChip(
						onClick = { finder.change { it.without(suggestion.chip.part) } },
						label = {
							Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
								Text("Without ${suggestion.chip.title}", color = lucent.ink)
								Text(titles(suggestion.count), color = lucent.ink2)
							}
						},
					)
				}
				TextAction("Clear all", finder::clear)
			}
		}
	}
}
