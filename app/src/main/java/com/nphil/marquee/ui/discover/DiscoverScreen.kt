package com.nphil.marquee.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverGenre
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrCatalogue
import com.nphil.marquee.core.SeerrGenre
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrRequest
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.ui.LocalNavigator
import com.nphil.marquee.ui.browse.ActionButton
import com.nphil.marquee.ui.browse.posterMinWidth
import com.nphil.marquee.ui.components.BrowseList
import com.nphil.marquee.ui.browse.PosterGridMetrics
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.SectionHeader
import com.nphil.marquee.ui.components.ShelfRow
import com.nphil.marquee.ui.components.cardHeight
import com.nphil.marquee.ui.components.pressable
import com.nphil.marquee.ui.requests.DiscoverModel
import com.nphil.marquee.ui.requests.MyRequestsModel
import com.nphil.marquee.ui.requests.ShelvesSkeleton
import com.nphil.marquee.ui.requests.TmdbArt
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** Watched titles start hidden here, which is what the page is for, so it is no filter anyone has to clear. */
private val DiscoverBase = DiscoverChoice(hideWatched = true, hidesWatchedFromStart = true)

/**
 * Discover: the profile's requests and how they stand, then shelves of titles that are not in the library. Without
 * Seerr it offers to connect it.
 */
@Composable
fun DiscoverScreen(container: AppContainer, onRequests: () -> Unit, onSetUp: () -> Unit, onBack: (() -> Unit)? = null) {
	val seerr by container.seerr.config.collectAsStateWithLifecycle()
	val finder = rememberFinder(container, FinderPlace.Discover, key = "home", base = DiscoverBase)
	FindingPage(
		finder = finder,
		title = { PageTitle("Discover") },
		onBack = onBack,
		canFind = seerr.enabled,
		canSearch = seerr.enabled,
		search = { close -> DiscoverSearch(container, close) },
	) {
		when {
			!seerr.loaded -> Unit
			seerr.enabled -> Landing(container, onRequests)
			else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				EmptyState(
					R.drawable.ic_explore,
					"Set up Discover",
					"Connect Seerr to find and download titles that are not in your library.",
				) { ActionButton(R.drawable.ic_dns, "Connect Seerr", onSetUp) }
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Landing(container: AppContainer, onRequests: () -> Unit) {
	val model = viewModel { DiscoverModel(container.seerr) }
	val mine = viewModel { MyRequestsModel(container.seerr) }
	val state by model.state.collectAsStateWithLifecycle()
	val requests by mine.state.collectAsStateWithLifecycle()
	val marks by container.feedback.marks.collectAsStateWithLifecycle()
	val navigator = LocalNavigator.current
	var pulled by remember { mutableStateOf(false) }
	// The page asks when it appears and when the app comes back; rows younger than five minutes are kept.
	LaunchedEffect(model) { model.load() }
	LifecycleEventEffect(Lifecycle.Event.ON_START) {
		model.load()
		mine.load()
	}
	LaunchedEffect(state.loading) { if (!state.loading) pulled = false }
	WatchRequests(container, requests.requests)
	val shelves = remember(state.shelves, marks) {
		state.shelves.map { shelf -> shelf.copy(titles = shelf.titles.filterNot { marks.hides(it, hideWatched = true) }) }.filter { !it.isEmpty }
	}
	val requested = remember(requests.requests) { requests.requests.mapNotNull(SeerrRequest::title).distinctBy(SeerrTitle::id).take(SHELF) }
	BoxWithConstraints(Modifier.fillMaxSize()) {
		val width = posterMinWidth(maxWidth) * if (LocalDensity.current.fontScale < PosterGridMetrics.LARGE_TEXT) 1f else 1.5f
		when {
			state.failed && requested.isEmpty() -> Centered {
				EmptyState(
					R.drawable.ic_cloud_off,
					"Seerr can't be reached",
					state.failure.orEmpty(),
					action = { RetryButton("Try again") { model.load(force = true) } },
				)
			}
			state.nothing && requested.isEmpty() -> Centered {
				EmptyState(R.drawable.ic_explore, "Nothing to discover", "There are no titles to show right now.")
			}
			shelves.isEmpty() && requested.isEmpty() -> ShelvesSkeleton(width, Modifier.padding(top = Space.s2))
			else -> PullToRefreshBox(
				isRefreshing = pulled && state.loading,
				onRefresh = {
					pulled = true
					model.load(force = true)
					mine.load()
				},
				modifier = Modifier.fillMaxSize(),
			) {
				val list = rememberLazyListState()
				// Rows answer in any order. One landing above the first must not push a list still at its top down.
				remember(shelves, requested.isEmpty()) {
					Snapshot.withoutReadObservation {
						if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0) list.requestScrollToItem(0)
					}
				}
				BrowseList(
					state = list,
					modifier = Modifier.fillMaxSize().testTag("discover.shelves"),
					contentPadding = PaddingValues(top = Space.s2, bottom = Space.s7),
					verticalArrangement = Arrangement.spacedBy(Space.s5),
				) {
					if (requests.failure != null || state.failed) {
						item(key = "away", contentType = "away") { SeerrAway(requests.loadedAt, Modifier.padding(horizontal = Space.inset)) }
					}
					if (requested.isNotEmpty()) {
						item(key = "requests", contentType = "requests") {
							Column {
								SectionHeader("My requests", onSeeAll = onRequests)
								ShelfRow(requested, key = { it.id }) { title -> RequestPoster(title, width) }
							}
						}
					}
					items(shelves, key = { it.row.id }, contentType = { if (it.titles.isEmpty()) "genres" else "titles" }) { shelf ->
						Column {
							if (shelf.titles.isNotEmpty()) {
								SectionHeader(shelf.row.title, onSeeAll = {
									navigator?.openFinding(shelf.row.title, FinderPlace.Discover, shelf.row.whole(), trending = shelf.row.filter == null)
								})
								ShelfRow(shelf.titles, key = { it.id }) { title -> DiscoverPoster(title, width) }
							} else {
								SectionHeader(shelf.row.title)
								ShelfRow(shelf.genres, key = { it.id }) { genre ->
									GenreCard(genre, width * 3 / 2) {
										val kind = shelf.row.genres ?: SeerrKind.Movie
										navigator?.openFinding(genre.name, FinderPlace.Discover, genre.whole(kind), trending = false)
									}
								}
							}
						}
					}
				}
			}
		}
	}
}

/** How many of the newest requests the shelf holds; the whole list is behind its arrow. */
private const val SHELF = 20

/** Keeps the state of [requests] current while the page is on screen. */
@Composable
internal fun WatchRequests(container: AppContainer, requests: List<SeerrRequest>) {
	val subjects = remember(requests) { requests.mapNotNull { request -> request.tmdbId?.let { RequestSubject(request.kind, it) } }.distinct() }
	if (subjects.isEmpty()) return
	val lifecycle = LocalLifecycleOwner.current
	LaunchedEffect(container, subjects, lifecycle) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { container.requestWatch.watch(subjects) }
	}
}

/** The whole list behind a shelf. */
private fun SeerrCatalogue.Row.whole(): DiscoverChoice {
	return DiscoverBase.copy(kind = filter?.kind ?: SeerrKind.Movie, upcoming = filter?.upcoming == true)
}

private fun SeerrGenre.whole(kind: SeerrKind): DiscoverChoice = DiscoverBase.copy(kind = kind, genres = listOf(DiscoverGenre(id, name)))

/** Seerr stopped answering: what is shown is what it last said. */
@Composable
internal fun SeerrAway(loadedAt: Long?, modifier: Modifier = Modifier) {
	Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
		Icon(painterResource(R.drawable.ic_cloud_off), contentDescription = null, tint = lucent.warning, modifier = Modifier.size(20.dp))
		val ago = loadedAt?.let { ((System.currentTimeMillis() - it) / 60_000).coerceAtLeast(1) }
		Text(
			if (ago == null) "Seerr can't be reached." else "Seerr can't be reached. Shown as of $ago min ago.",
			style = MaterialTheme.typography.bodyMedium,
			color = lucent.ink,
		)
	}
}

@Composable
internal fun Centered(content: @Composable () -> Unit) {
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

/** A genre: TMDB's backdrop for it with the name under it, never over it. */
@Composable
private fun GenreCard(genre: SeerrGenre, width: Dp, onClick: () -> Unit) {
	Column(
		modifier = Modifier.width(width).pressable(onClick).semantics(mergeDescendants = true) { contentDescription = genre.name },
		verticalArrangement = Arrangement.spacedBy(Space.s1),
	) {
		TmdbArt(genre.backdropPath, width, cardHeight(width), Modifier.clip(RoundedCornerShape(Radius.card)))
		Text(
			genre.name,
			style = MaterialTheme.typography.bodyMedium,
			fontWeight = FontWeight.SemiBold,
			color = lucent.ink,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
