package com.nphil.marquee.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.ui.browse.GridSkeleton
import com.nphil.marquee.ui.browse.PosterGridMetrics
import com.nphil.marquee.ui.components.BrowseScaffold
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.pageScroll
import com.nphil.marquee.ui.requests.SearchModel
import com.nphil.marquee.ui.search.SearchTopBar
import com.nphil.marquee.ui.theme.Space

/** Discover's search: every movie and TV show Seerr knows, each marked when it is owned or on its way. */
@Composable
internal fun DiscoverSearch(container: AppContainer, onBack: () -> Unit) {
	val model = viewModel { SearchModel(container.seerr) }
	val text by model.text.collectAsStateWithLifecycle()
	val state by model.state.collectAsStateWithLifecycle()
	BrowseScaffold(topBar = { SearchTopBar(text, "Movies and TV shows", model::edit, onBack) }) { padding ->
		BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
			val metrics = PosterGridMetrics.of(maxWidth - Space.inset * 2, LocalDensity.current.fontScale)
			when (val shown = state) {
				SearchModel.State.Idle -> Centered { EmptyState(R.drawable.ic_search, "Search Discover", "Find a movie or TV show to download.") }
				SearchModel.State.Loading -> GridSkeleton(metrics, Modifier.padding(start = Space.inset, top = Space.s2))
				is SearchModel.State.Failed -> Centered {
					EmptyState(R.drawable.ic_cloud_off, "Seerr can't be reached", shown.message, action = { RetryButton("Try again", model::retry) })
				}
				is SearchModel.State.Found -> if (shown.titles.isEmpty()) {
					Centered { EmptyState(R.drawable.ic_search, "No results for “${shown.query}”", "Check the spelling or try another word.") }
				} else {
					val grid = rememberLazyGridState()
					LazyVerticalGrid(
						columns = GridCells.Fixed(metrics.columns),
						modifier = Modifier.fillMaxSize().pageScroll(grid),
						state = grid,
						contentPadding = PaddingValues(start = Space.inset, end = Space.inset, top = Space.s2, bottom = Space.s7),
						horizontalArrangement = Arrangement.spacedBy(metrics.gutter),
						verticalArrangement = Arrangement.spacedBy(Space.s5),
					) {
						items(shown.titles, key = { it.id }) { title -> DiscoverPoster(title, metrics.cellWidth) }
					}
				}
			}
		}
	}
}
