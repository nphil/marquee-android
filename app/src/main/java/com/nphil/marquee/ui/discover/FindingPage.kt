package com.nphil.marquee.ui.discover

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.discover.FinderModel
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.ui.Finding
import com.nphil.marquee.ui.components.BackArrow
import com.nphil.marquee.ui.components.BrowseScaffold
import com.nphil.marquee.ui.search.SearchScreen
import com.nphil.marquee.ui.theme.lucent

/** The finder of one page, kept with it. [key] tells pages of one place apart. */
@Composable
internal fun rememberFinder(
	container: AppContainer,
	place: FinderPlace,
	key: String,
	base: DiscoverChoice = DiscoverChoice(kind = place.kind ?: SeerrKind.Movie),
	whole: Boolean = false,
	trending: Boolean = false,
): FinderModel = viewModel(key = "finder:${place.name}:$key") {
	FinderModel(container, place, base, whole, trending, createSavedStateHandle())
}

/**
 * A page that finds titles: Search, Refine and Moods at its top right, what is picked under its title, and either its
 * own content or, while something is picked, the results in its place. Back lets go of what is picked before it leaves
 * the page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FindingPage(
	finder: FinderModel,
	title: @Composable () -> Unit,
	modifier: Modifier = Modifier,
	onBack: (() -> Unit)? = null,
	canFind: Boolean = true,
	canSearch: Boolean = true,
	actions: @Composable () -> Unit = {},
	search: @Composable (close: () -> Unit) -> Unit,
	content: @Composable () -> Unit,
) {
	var searching by rememberSaveable { mutableStateOf(false) }
	// The page keeps its place in its lists while the search or the results are shown instead.
	val kept = rememberSaveableStateHolder()
	if (searching) {
		BackHandler { searching = false }
		search { searching = false }
		return
	}
	val choice by finder.choice.collectAsStateWithLifecycle()
	kept.SaveableStateProvider("page") {
		BackHandler(enabled = onBack != null) { onBack?.invoke() }
		BackHandler(enabled = canFind && finder.chips(choice).isNotEmpty()) { finder.clear() }
		BrowseScaffold(
			modifier = modifier,
			topBar = {
				TopAppBar(
					title = title,
					navigationIcon = { onBack?.let { BackArrow(it) } },
					actions = {
						actions()
						if (canSearch) FinderGroup(finder, onSearch = { searching = true }, canFind = canFind)
					},
					colors = TopAppBarDefaults.topAppBarColors(containerColor = lucent.canvas, scrolledContainerColor = lucent.canvas),
				)
			},
		) { padding ->
			Column(Modifier.padding(padding).fillMaxSize()) {
				if (canFind) ChoiceChips(finder)
				Crossfade(
					targetState = canFind && finder.showsResults(choice),
					modifier = Modifier.weight(1f),
					animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
					label = "found",
				) { results ->
					kept.SaveableStateProvider(results) {
						if (results) {
							Column(Modifier.fillMaxSize()) {
								val found by finder.found.collectAsStateWithLifecycle()
								ResultsBar(finder, found)
								FinderResults(finder, Modifier.weight(1f))
							}
						} else {
							content()
						}
					}
				}
			}
		}
	}
}

/** A list opened from a shelf, a genre or a theme. Its name stays for as long as it still says what is listed. */
@Composable
internal fun FindingScreen(container: AppContainer, route: Finding, onBack: () -> Unit) {
	val finder = rememberFinder(container, route.place, key = "", base = route.base, whole = true, trending = route.trending)
	val choice by finder.choice.collectAsStateWithLifecycle()
	val sort by finder.sort.collectAsStateWithLifecycle()
	FindingPage(
		finder = finder,
		title = { PageTitle(if (finder.keepsName(choice, sort)) route.title else choice.kind.plural) },
		onBack = onBack,
		search = { close -> PlaceSearch(container, close, route.place.kind) },
	) {}
}

/** The search of everything, for a page that does not know its place. */
@Composable
internal fun PlaceSearch(container: AppContainer, onBack: () -> Unit, kind: SeerrKind? = null) {
	val place by container.browse.source.place.collectAsStateWithLifecycle()
	place?.let { SearchScreen(container.browse, it, onBack, kind = kind) }
}

@Composable
internal fun PageTitle(text: String) = Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
