package com.nphil.marquee.ui.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.core.SeerrRequest
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.ui.browse.GridSkeleton
import com.nphil.marquee.ui.browse.PosterGridMetrics
import com.nphil.marquee.ui.components.BackArrow
import com.nphil.marquee.ui.components.BrowseScaffold
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.pageScroll
import com.nphil.marquee.ui.requests.MyRequestsModel
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** Everything the profile asked for, newest first, each poster saying how it stands. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyRequestsScreen(container: AppContainer, onBack: (() -> Unit)? = null) {
	val model = viewModel { MyRequestsModel(container.seerr) }
	val state by model.state.collectAsStateWithLifecycle()
	var pulled by remember { mutableStateOf(false) }
	LifecycleEventEffect(Lifecycle.Event.ON_START) { model.load() }
	LaunchedEffect(state.loading) { if (!state.loading) pulled = false }
	WatchRequests(container, state.requests)
	BackHandler(enabled = onBack != null) { onBack?.invoke() }
	val titles = remember(state.requests) { state.requests.mapNotNull(SeerrRequest::title).distinctBy(SeerrTitle::id) }
	BrowseScaffold(
		topBar = {
			TopAppBar(
				title = { PageTitle("My requests") },
				navigationIcon = { onBack?.let { BackArrow(it) } },
				colors = TopAppBarDefaults.topAppBarColors(containerColor = lucent.canvas, scrolledContainerColor = lucent.canvas),
			)
		},
	) { padding ->
		BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
			val metrics = PosterGridMetrics.of(maxWidth - Space.inset * 2, LocalDensity.current.fontScale)
			when {
				titles.isEmpty() && state.failure != null -> Centered {
					EmptyState(R.drawable.ic_cloud_off, "Seerr can't be reached", state.failure.orEmpty(), action = { RetryButton("Try again", model::load) })
				}
				!state.loaded -> GridSkeleton(metrics, Modifier.padding(start = Space.inset, top = Space.s3))
				titles.isEmpty() -> Centered {
					EmptyState(R.drawable.ic_playlist_add_check, "No requests yet", "Titles you download from Discover are listed here with their progress.")
				}
				else -> PullToRefreshBox(
					isRefreshing = pulled && state.loading,
					onRefresh = {
						pulled = true
						model.load()
					},
					modifier = Modifier.fillMaxSize(),
				) {
					val grid = rememberLazyGridState()
					LazyVerticalGrid(
						columns = GridCells.Fixed(metrics.columns),
						modifier = Modifier.fillMaxSize().pageScroll(grid),
						state = grid,
						contentPadding = PaddingValues(start = Space.inset, end = Space.inset, top = Space.s3, bottom = Space.s7),
						horizontalArrangement = Arrangement.spacedBy(metrics.gutter),
						verticalArrangement = Arrangement.spacedBy(Space.s5),
					) {
						if (state.failure != null) item(key = "away", span = { GridItemSpan(maxLineSpan) }) { SeerrAway(state.loadedAt) }
						items(titles, key = { it.id }) { title -> RequestPoster(title, metrics.cellWidth) }
					}
				}
			}
		}
	}
}
