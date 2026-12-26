package com.nphil.marquee.ui.detail

import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.core.ArrKind
import com.nphil.marquee.core.CoreException
import com.nphil.marquee.core.DeleteOutcome
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverTheme
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.TrailerTitle
import com.nphil.marquee.core.Watchlist
import com.nphil.marquee.core.backdropPath
import com.nphil.marquee.core.formatChips
import com.nphil.marquee.core.posterPath
import com.nphil.marquee.core.versionLabel
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.playback.ThemeMusicEffect
import com.nphil.marquee.playback.TrailerPlan
import com.nphil.marquee.ui.Navigator
import com.nphil.marquee.ui.components.BrowseList
import com.nphil.marquee.ui.components.EmptyState
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.cardHeight
import com.nphil.marquee.ui.components.forPage
import com.nphil.marquee.ui.downloads.downloadAction
import com.nphil.marquee.ui.player.LocalDockRoom
import com.nphil.marquee.ui.requests.WideBreakpoint
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** The top bar below the status bar. */
private val BarHeight = Size.rowMin

/** Wide enough for the actions and the overview to stand side by side under the hero. */
private val PairBreakpoint = 600.dp

/** Sideways the picture takes the end of the page and the text its start, with the picture fading out where they meet. */
private const val HERO_SHARE = 0.68f
private const val TEXT_SHARE = 0.42f

/** Any title's page: a movie, show, season or episode of the library (DESIGN §8.3 and §8.4), or one it does not have. */
@Composable
internal fun DetailScreen(container: AppContainer, subject: TitleSubject, navigator: Navigator) {
	val model = viewModel { DetailModel(container, subject) }
	val state by model.state.collectAsStateWithLifecycle()
	val seerr by model.discovery.state.collectAsStateWithLifecycle()
	val changes by container.changes.state.collectAsStateWithLifecycle()
	val item = state.item
	// A title deleted here, or from a page above this one, takes its page with it.
	LaunchedEffect(item, changes.deleted) {
		if (item != null && changes.deleted.contains(item)) navigator.back()
	}
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow() } }
	val onTop = lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
	val listState = rememberLazyListState()
	val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 240 } }
	// A show's page, and each of its seasons', plays the show's theme tune; another page or the app leaving covers it.
	ThemeMusicEffect(item?.takeIf { it.type == MediaType.Show || it.type == MediaType.Season }, covered = !onTop)
	val facts = remember(item, seerr.title, state.onServer) {
		TitleFacts.of(item, seerr.title, state.onServer)
			?: (subject as? TitleSubject.Online)?.route?.takeIf { it.name.isNotBlank() }?.let { TitleFacts(it.name, meta = it.year?.toString()) }
	}
	Box(Modifier.fillMaxSize().background(lucent.canvas)) {
		val failure = state.failure
		val seerrFailure = seerr.failure
		when {
			facts != null || (failure == null && seerrFailure == null) ->
				DetailPage(container, subject, facts, state, seerr, model, navigator, listState, onTop)
			failure != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				LoadFailure(failure, container.session.state.value.server?.name ?: "the server", model::retry)
			}
			else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				EmptyState(R.drawable.ic_cloud_off, "Can't load title", seerrFailure.orEmpty(), action = { RetryButton("Retry", onClick = model.discovery::reload) })
			}
		}
		TopBar(if (scrolled) facts?.name else null, scrolled, navigator::back)
	}
}

@Composable
internal fun LoadFailure(kind: CoreException.Kind, server: String, retry: () -> Unit) {
	val unreachable = kind == CoreException.Kind.Unreachable || kind == CoreException.Kind.NoConnections
	EmptyState(
		icon = if (unreachable) R.drawable.ic_wifi_off else R.drawable.ic_error,
		title = if (unreachable) "Can't reach $server" else "Couldn't open this",
		message = if (unreachable) "Check that it is on and this tablet is online." else "$server sent an answer Marquee did not expect.",
		action = { RetryButton("Retry", onClick = retry) },
	)
}

/** Static fills where the title, actions and synopsis will be, swapped for them atomically (DESIGN §11). The hero is not one: it is on screen from the first frame. */
@Composable
private fun HeaderSkeleton(modifier: Modifier) {
	Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s3)) {
		listOf(0.6f, 0.4f, 0.8f).forEach { fraction ->
			Box(Modifier.fillMaxWidth(fraction).height(Space.s5).clip(RoundedCornerShape(Radius.control)).background(lucent.trackOff))
		}
	}
}

/** The back button, over the page: clear at rest, glass with the title once the page scrolls under it. */
@Composable
internal fun TopBar(title: String?, scrolled: Boolean, onBack: () -> Unit) {
	val glass by animateColorAsState(if (scrolled) lucent.glass else Color.Transparent, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "bar")
	val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
	Row(
		modifier = Modifier.fillMaxWidth().background(glass).padding(top = top).height(BarHeight).padding(horizontal = Space.s2),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		Box(
			modifier = Modifier
				.size(Size.target)
				.clip(CircleShape)
				.background(if (scrolled) Color.Transparent else lucent.glass)
				.clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack),
			contentAlignment = Alignment.Center,
		) {
			Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back", tint = lucent.ink)
		}
		if (title != null) {
			Text(title, style = MaterialTheme.typography.titleMedium, color = lucent.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
private fun DetailPage(
	container: AppContainer,
	subject: TitleSubject,
	facts: TitleFacts?,
	state: DetailState,
	seerr: TitleDiscovery.State,
	model: DetailModel,
	navigator: Navigator,
	listState: LazyListState,
	onTop: Boolean,
) {
	BoxWithConstraints(Modifier.fillMaxSize()) {
		val item = state.item
		val wide = maxWidth >= WideBreakpoint
		// The player's bar, while it shows, sits above the navigation bar and takes the room under the page.
		val bottom = WindowInsets.navigationBars.forPage().calculateBottomPadding() + LocalDockRoom.current
		var version by rememberSaveable { mutableIntStateOf(0) }
		val versionIndex = version.coerceIn(0, maxOf(0, (item?.media?.size ?: 1) - 1))
		var tracksOpen by rememberSaveable { mutableStateOf(false) }
		var showAirings by rememberSaveable(item?.ratingKey) { mutableStateOf(false) }
		var picked by rememberSaveable { mutableStateOf(emptyList<Int>()) }
		var deleting by remember { mutableStateOf<DeleteTarget?>(null) }
		val heroWidth = if (wide) maxWidth * HERO_SHARE else maxWidth
		val heroPx = with(LocalDensity.current) { cardHeight(heroWidth).toPx() }
		val heroOnScreen by remember(heroPx) { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < heroPx / 2 } }
		val picture = heroPicture(subject, state, seerr, navigator, onTop && heroOnScreen)
		val context = LocalContext.current
		val looks by remember(seerr.subject?.kind) {
			container.arrServices.saved(if (seerr.subject?.kind == SeerrKind.Tv) ArrKind.Sonarr else ArrKind.Radarr)
		}.collectAsStateWithLifecycle()
		val trailer = remember(state.extras, item?.primaryExtraKey) { trailerOf(state.extras, item?.primaryExtraKey) }
		val actions = TitleActions(
			detail = state,
			seerr = seerr,
			target = if (state.onServer && item != null) playTarget(item, state) else null,
			searches = looks != null,
			picked = picked.toSet(),
			onPick = { picked = it.toList() },
			onRequest = { is4K ->
				model.discovery.request(is4K, picked.toSet())
				picked = emptyList()
			},
			onAnotherCopy = model.discovery::anotherCopy,
			onAskSeerr = model.discovery::reload,
			onPlay = { fromStart -> item?.let { playTarget(it, state) }?.let { navigator.openPlayer(it, fromStart) } },
			onWatched = { item?.let { model.setWatched(it.ratingKey, !it.isWatched) } },
			onWatchlist = model::toggleWatchlist,
			onTrailer = trailer?.let { extra -> { navigator.openExtra(extra) } },
			onTracks = { tracksOpen = true },
			onRecord = if (item?.type == MediaType.Show) ({ showAirings = true }) else null,
			onShare = { share(context, facts?.name.orEmpty(), state.guid ?: item?.guid) },
			save = downloadAction(item, versionIndex, container.downloads, navigator, state.onServer),
			onDeleteVersion = { if (item != null) deleting = DeleteTarget.Version(item, versionIndex) },
			onDelete = { if (item != null) deleting = DeleteTarget.Title(item) },
		)
		val openTheme: (DiscoverTheme) -> Unit = { theme ->
			val kind = seerr.subject?.kind
			if (kind != null) navigator.openFinding(theme.name, FinderPlace.Everything, DiscoverChoice(kind = kind, themes = listOf(theme)))
		}
		BrowseList(
			state = listState,
			modifier = Modifier.fillMaxSize(),
			contentPadding = PaddingValues(bottom = bottom + Space.s8 * 2),
		) {
			item(key = "header", contentType = "header") {
				val block: @Composable () -> Unit = { DetailsBlock(item, facts, state, versionIndex, { version = it }, { tracksOpen = true }) }
				if (wide) {
					WideHeader(picture, facts, state, seerr, navigator, actions, maxWidth, heroWidth, block, openTheme)
				} else {
					CompactHeader(picture, facts, state, seerr, navigator, actions, maxWidth, block)
				}
			}
			if (facts != null) {
				if (actions.offersMore) {
					item(key = "more-seasons", contentType = "more-seasons") {
						MoreSeasons(actions.page!!, actions.picked, actions.onPick, seerr.sending) { actions.onRequest(false) }
					}
				}
				if (item != null) seasonsSection(state, model, navigator, wide)
				castSection(facts.cast, navigator)
				extrasSection(state, navigator)
				relatedSection(state, navigator)
				if (!wide) themesSection(facts.themes, openTheme)
				aboutSection(facts.about)
			}
		}
		if (tracksOpen) {
			item?.media?.getOrNull(versionIndex)?.parts?.firstOrNull()?.let { part ->
				TracksSheet(part, onDismiss = { tracksOpen = false })
			}
		}
		if (showAirings && item != null) {
			com.nphil.marquee.ui.live.ShowRecordingAirings(container, item.title) { showAirings = false }
		}
		deleting?.let { target ->
			val arrLink by container.arrServices.saved(DeleteWording.arrKind(target.item)).collectAsStateWithLifecycle()
			val seerrOn by container.seerr.enabled.collectAsStateWithLifecycle()
			DeleteDialogs(
				target = target,
				places = (target as? DeleteTarget.Title)?.let { DeleteWording.places(it.item, arrLink != null, seerrOn) }.orEmpty(),
				onDismiss = { deleting = null },
				run = { done ->
					when (target) {
						is DeleteTarget.Title -> model.delete(target.item) { outcome ->
							if (outcome == DeleteOutcome.Deleted) {
								deleting = null
								navigator.back()
							}
							done(outcome)
						}
						is DeleteTarget.Version -> {
							val media = target.item.media[target.index]
							model.deleteVersion(target.item, media.id, media.versionLabel) { outcome ->
								if (outcome == DeleteOutcome.Deleted) deleting = null
								done(outcome)
							}
						}
					}
				},
			)
		}
	}
}

/** What the hero shows. A title opened from Discover keeps its picture and its trailer when the library's page takes over. */
@Composable
private fun heroPicture(subject: TitleSubject, state: DetailState, seerr: TitleDiscovery.State, navigator: Navigator, visible: Boolean): HeroPicture {
	val key = when (subject) {
		is TitleSubject.Library -> subject.ratingKey
		is TitleSubject.Catalogue -> subject.item.ratingKey
		is TitleSubject.Online -> null
	}
	// The art of the poster that was tapped, read once: the hero draws it from the first frame and keeps it until its own has loaded.
	val carrier = remember { key?.let(navigator::originArt) }
	val videos = seerr.title?.page?.trailers.orEmpty()
	val plan = if (subject is TitleSubject.Online) {
		val named = subject.route.trailer ?: seerr.title?.page?.title?.let { TrailerTitle(it.kind, it.name, it.year, tmdbId = it.tmdbId) }
		remember(named, videos, seerr.isExpected) { named?.let { TrailerPlan(it, videos = videos, settled = !seerr.isExpected) } }
	} else {
		remember(state.item, state.extras, state.extrasKnown, state.onServer, videos) { trailerPlan(state, videos) }
	}
	val online = seerr.title?.page?.title?.takeIf { subject is TitleSubject.Online }
	val art = (online?.backdropPath ?: online?.posterPath)?.let { TitleArt(it, tmdb = true) } ?: state.item?.heroArt()
	return HeroPicture(key, art, carrier, plan, visible)
}

/** The hero across the page with the title over its fade; where there is room the overview stands beside the actions. */
@Composable
private fun CompactHeader(
	picture: HeroPicture,
	facts: TitleFacts?,
	state: DetailState,
	seerr: TitleDiscovery.State,
	navigator: Navigator,
	actions: TitleActions,
	width: Dp,
	details: @Composable () -> Unit,
) {
	val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
	val column = width - Space.inset * 2
	Box(Modifier.fillMaxWidth()) {
		Column {
			StatusStrip(picture, width)
			Hero(picture, width, beside = false, muteTop = MuteInset)
		}
		Column(
			Modifier.padding(top = top + cardHeight(width) - Space.s7, start = Space.inset, end = Space.inset),
			verticalArrangement = Arrangement.spacedBy(Space.s4),
		) {
			if (facts == null) {
				HeaderSkeleton(Modifier)
			} else {
				TitleBlock(facts, state, seerr, navigator)
				if (width >= PairBreakpoint) {
					val half = (column - Space.s5) / 2
					Row(horizontalArrangement = Arrangement.spacedBy(Space.s5)) {
						Box(Modifier.width(half)) { ActionBlock(actions, half, bleed = 0.dp) }
						Box(Modifier.width(half)) { details() }
					}
				} else {
					ActionBlock(actions, column, bleed = Space.inset)
					details()
				}
			}
		}
	}
}

@Composable
private fun WideHeader(
	picture: HeroPicture,
	facts: TitleFacts?,
	state: DetailState,
	seerr: TitleDiscovery.State,
	navigator: Navigator,
	actions: TitleActions,
	width: Dp,
	heroWidth: Dp,
	details: @Composable () -> Unit,
	onTheme: (DiscoverTheme) -> Unit,
) {
	val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
	val column = width * TEXT_SHARE
	Box(Modifier.fillMaxWidth().heightIn(min = cardHeight(heroWidth))) {
		Hero(picture, heroWidth, beside = true, muteTop = top + Space.s1, modifier = Modifier.align(Alignment.TopEnd))
		Column(
			Modifier.padding(start = Space.inset, top = top + BarHeight + Space.s2, bottom = Space.s4).width(column),
			verticalArrangement = Arrangement.spacedBy(Space.s4),
		) {
			if (facts == null) {
				HeaderSkeleton(Modifier)
			} else {
				TitleBlock(facts, state, seerr, navigator)
				ActionBlock(actions, column, bleed = 0.dp)
				details()
				ThemeChips(facts.themes, onTheme)
			}
		}
	}
}

@Composable
private fun TitleBlock(facts: TitleFacts, state: DetailState, seerr: TitleDiscovery.State, navigator: Navigator) {
	val item = state.item
	Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
		val showKey = item?.grandparentRatingKey
		if (item?.type == MediaType.Episode && showKey != null && item.grandparentTitle != null) {
			Row(
				Modifier
					.heightIn(min = Size.target)
					.clickable(role = Role.Button, onClickLabel = "Open ${item.grandparentTitle}") { navigator.openItem(showKey) },
				verticalAlignment = Alignment.CenterVertically,
			) {
				Text(item.grandparentTitle, style = MaterialTheme.typography.titleMedium, color = lucent.accentText)
				Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = lucent.accentText, modifier = Modifier.size(20.dp))
			}
		}
		if (facts.logo != null) {
			LogoArt(facts.logo, facts.name)
		} else {
			Text(
				facts.name,
				style = MaterialTheme.typography.displaySmall,
				color = lucent.ink,
				maxLines = 3,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.semantics { heading() },
			)
		}
		if (facts.meta != null) Text(facts.meta, style = MaterialTheme.typography.bodyLarge, color = lucent.ink2)
		Ratings(facts.scores, facts.star, expected = seerr.isExpected && item?.type != MediaType.Season && item?.type != MediaType.Episode)
		val chips = item?.media?.firstOrNull()?.formatChips.orEmpty()
		if (chips.isNotEmpty()) {
			Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) { chips.forEach { Chip(it) } }
		}
	}
}

/** What the title is about and which file plays: the version, the tagline, the synopsis and the tracks (DESIGN §8.3 items 4 to 6). */
@Composable
private fun DetailsBlock(item: PlexItem?, facts: TitleFacts?, state: DetailState, version: Int, onVersion: (Int) -> Unit, onTracks: () -> Unit) {
	Column(verticalArrangement = Arrangement.spacedBy(Space.s3)) {
		if (item != null && item.media.size > 1) VersionMenu(item, version, onVersion)
		facts?.tagline?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = lucent.ink) }
		if (!facts?.overview.isNullOrBlank()) Synopsis(facts.overview)
		if (state.onServer) TracksRow(item?.media?.getOrNull(version)?.parts?.firstOrNull(), onTracks)
	}
}

/** Where a title's own link is shared from. */
private fun share(context: Context, name: String, guid: String?) {
	val url = Watchlist.shareUrl(guid) ?: return
	val send = Intent(Intent.ACTION_SEND).apply {
		type = "text/plain"
		putExtra(Intent.EXTRA_SUBJECT, name)
		putExtra(Intent.EXTRA_TEXT, url)
	}
	context.startActivity(Intent.createChooser(send, null))
}

/** A title, or one version of it, to remove from the server's disk. */
private sealed interface DeleteTarget {
	val item: PlexItem

	data class Title(override val item: PlexItem) : DeleteTarget

	data class Version(override val item: PlexItem, val index: Int) : DeleteTarget
}

/**
 * Asks before deleting, as the iPhone does (Cancel is the way out), then deletes and says how it went: a turned-off
 * server setting can't be retried, a failed delete can. [places] are the services that also drop the title, which the
 * question names.
 */
@Composable
private fun DeleteDialogs(target: DeleteTarget, places: List<String>, onDismiss: () -> Unit, run: ((DeleteOutcome) -> Unit) -> Unit) {
	var failure by remember { mutableStateOf<DeleteOutcome?>(null) }
	var working by remember { mutableStateOf(false) }
	val item = target.item
	val result = failure
	if (result == null) {
		AlertDialog(
			onDismissRequest = { if (!working) onDismiss() },
			title = {
				Text(
					when (target) {
						is DeleteTarget.Title -> "Delete “${item.title}”?"
						is DeleteTarget.Version -> "Delete this version of “${item.title}”?"
					},
				)
			},
			text = {
				Text(
					when (target) {
						is DeleteTarget.Title -> DeleteWording.message(item, places)
						is DeleteTarget.Version ->
							"The ${item.media[target.index].versionLabel} file is removed from the server's disk. The other versions stay. This can't be undone."
					},
				)
			},
			confirmButton = {
				TextButton(
					enabled = !working,
					onClick = {
						working = true
						run { outcome ->
							working = false
							if (outcome != DeleteOutcome.Deleted) failure = outcome
						}
					},
					colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = lucent.danger),
				) { Text("Delete") }
			},
			dismissButton = { TextButton(enabled = !working, onClick = onDismiss) { Text("Cancel") } },
		)
	} else {
		val off = result == DeleteOutcome.NotAllowed
		AlertDialog(
			onDismissRequest = onDismiss,
			title = { Text(if (off) "Deleting Is Turned Off" else "Couldn't Delete") },
			text = {
				Text(
					if (off) {
						"The server doesn't allow deleting media. Its owner can turn on Allow media deletion in the Plex server's Settings, under Library."
					} else {
						"“${item.title}” is still on the server. Check the connection, then try again."
					},
				)
			},
			confirmButton = {
				if (off) {
					TextButton(onClick = onDismiss) { Text("OK") }
				} else {
					TextButton(onClick = { failure = null }) { Text("Retry") }
				}
			},
			dismissButton = if (off) null else ({ TextButton(onClick = onDismiss) { Text("Cancel") } }),
		)
	}
}
