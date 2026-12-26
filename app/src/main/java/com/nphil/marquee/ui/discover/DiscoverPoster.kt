package com.nphil.marquee.ui.discover

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.browse.ItemActions
import com.nphil.marquee.container
import com.nphil.marquee.core.RequestSubject
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.core.TitleScores
import com.nphil.marquee.core.findInCatalogue
import com.nphil.marquee.discover.DiscoverMark
import com.nphil.marquee.discover.RequestWords
import com.nphil.marquee.seerr.SeerrText
import com.nphil.marquee.ui.LocalNavigator
import com.nphil.marquee.ui.Navigator
import com.nphil.marquee.ui.browse.ActionMenu
import com.nphil.marquee.ui.browse.MenuAction
import com.nphil.marquee.ui.components.ProgressBar
import com.nphil.marquee.ui.components.posterHeight
import com.nphil.marquee.ui.components.pressable
import com.nphil.marquee.ui.requests.StatusDisc
import com.nphil.marquee.ui.requests.TmdbArt
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * A title that is not in the library: its art with a mark once it is on its way, its scores and its name. A tap opens
 * its page, or does [onOpen]; holding it offers what can be done without opening it.
 */
@Composable
fun DiscoverPoster(title: SeerrTitle, width: Dp, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
	val container = LocalContext.current.container
	val navigator = LocalNavigator.current
	val words = requestWords(container, title)
	val scores = rememberScores(container, title.kind, title.tmdbId)
	var menu by remember { mutableStateOf(false) }
	Box(modifier) {
		PosterColumn(
			title, width, words,
			spoken = listOfNotNull(title.name, title.year?.toString(), words?.text, scores?.spoken()).joinToString(", "),
			onClick = { if (onOpen != null) onOpen() else navigator?.openDiscover(title.kind, title.tmdbId, title.name, title.year) },
			onLongClick = { menu = true },
		) {
			ScoreLine(scores)
			PosterName(title.name, lines = 2)
		}
		if (menu && navigator != null) {
			ActionMenu(true, { menu = false }, remember(title, words == null) { discoverActions(container, navigator, title, words == null) })
		}
	}
}

/** One of the profile's requests: its art, a bar while a real percentage is known, and how it stands. */
@Composable
internal fun RequestPoster(title: SeerrTitle, width: Dp, modifier: Modifier = Modifier) {
	val container = LocalContext.current.container
	val navigator = LocalNavigator.current
	val words = requestWords(container, title)
	PosterColumn(
		title, width, words,
		spoken = listOfNotNull(title.name, words?.text).joinToString(", "),
		onClick = { navigator?.openDiscover(title.kind, title.tmdbId, title.name, title.year) },
		onLongClick = null,
		modifier = modifier.testTag("request.${title.id}"),
	) {
		// The room stays while there is no bar, so nothing moves when a download starts.
		words?.fraction?.let { ProgressBar(it) } ?: Spacer(Modifier.height(3.dp))
		Text(
			words?.text ?: " ",
			style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
			fontWeight = FontWeight.SemiBold,
			color = words.color(),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
		PosterName(title.name, lines = 1)
	}
}

@Composable
internal fun RequestWords?.color(): Color = when (this?.tone) {
	RequestWords.Tone.Moving -> lucent.accentText
	RequestWords.Tone.Problem -> lucent.danger
	else -> lucent.ink2
}

@Composable
private fun PosterColumn(
	title: SeerrTitle,
	width: Dp,
	words: RequestWords?,
	spoken: String,
	onClick: () -> Unit,
	onLongClick: (() -> Unit)?,
	modifier: Modifier = Modifier,
	caption: @Composable () -> Unit,
) {
	val shape = RoundedCornerShape(if (width >= 96.dp) Radius.tile else Radius.control)
	Column(
		modifier = modifier
			.width(width)
			.pressable(onClick, onLongClick, if (onLongClick == null) null else "More options")
			.semantics(mergeDescendants = true) { contentDescription = spoken },
		verticalArrangement = Arrangement.spacedBy(Space.s1),
	) {
		Box {
			TmdbArt(title.posterPath, width, posterHeight(width), Modifier.clip(shape))
			StatusDisc(words?.mark)
		}
		Column(Modifier.clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(Space.s1 / 2)) { caption() }
	}
}

@Composable
private fun PosterName(name: String, lines: Int) {
	Text(
		name,
		style = MaterialTheme.typography.bodySmall,
		fontWeight = FontWeight.SemiBold,
		color = lucent.ink,
		maxLines = lines,
		overflow = TextOverflow.Ellipsis,
	)
}

/** How the request for [title] stands: what the apps behind Seerr say, or Seerr's own word until they were asked. */
@Composable
private fun requestWords(container: AppContainer, title: SeerrTitle): RequestWords? {
	val report by remember(title.id) { container.requestWatch.reports.map { it[title.id] }.distinctUntilChanged() }
		.collectAsStateWithLifecycle(container.requestWatch.reports.value[title.id])
	return remember(report, title.badge) { RequestWords.of(report, title.badge) }
}

/** The scores of a title, asked for once its poster has been on screen for a moment, so a fling asks for none. */
@Composable
private fun rememberScores(container: AppContainer, kind: SeerrKind, tmdbId: Int): TitleScores? {
	val shelf = container.scores
	val scores by remember(kind, tmdbId) { shelf.of(kind, tmdbId) }.collectAsStateWithLifecycle()
	if (scores == null) {
		LaunchedEffect(kind, tmdbId) {
			delay(SCORES_AFTER_MS)
			shelf.want(kind, tmdbId)
			try {
				awaitCancellation()
			} finally {
				shelf.drop(kind, tmdbId)
			}
		}
	}
	return scores
}

private const val SCORES_AFTER_MS = 200L

/**
 * IMDb's stars, the critics and the audience on one line. The line has its height from the start, so scores that come
 * later move nothing. TMDB's own score stands in where IMDb's is not known.
 */
@Composable
internal fun ScoreLine(scores: TitleScores?, modifier: Modifier = Modifier) {
	val alpha = animateFloatAsState(if (scores == null) 0f else 1f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "scores")
	// Scores the poster has no room for are left out whole.
	FlowRow(
		modifier = modifier.graphicsLayer { this.alpha = alpha.value },
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		maxLines = 1,
	) {
		val stars = scores?.imdb ?: scores?.tmdb
		if (stars != null) Score(R.drawable.ic_star_filled, lucent.warning, String.format(Locale.ROOT, "%.1f", stars))
		scores?.critics?.let { Score(R.drawable.ic_nutrition_filled, lucent.danger, it.toString()) }
		scores?.audience?.let { Score(R.drawable.ic_groups_filled, lucent.info, it.toString()) }
		if (scores == null || (stars == null && scores.critics == null && scores.audience == null)) {
			Text(" ", style = MaterialTheme.typography.bodySmall)
		}
	}
}

@Composable
private fun Score(@DrawableRes icon: Int, tint: Color, value: String) {
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
		Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
		Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = lucent.ink2, maxLines = 1)
	}
}

/** "IMDb 7.8, critics 91 percent, audience 88 percent". */
internal fun TitleScores.spoken(): String? = listOfNotNull(
	imdb?.let { "IMDb $it" } ?: tmdb?.let { "TMDB ${String.format(Locale.ROOT, "%.1f", it)}" },
	critics?.let { "critics $it percent" },
	audience?.let { "audience $it percent" },
).joinToString(", ").ifEmpty { null }

/** What holding a title offers. A series is asked for on its page, where its seasons are. */
private fun discoverActions(container: AppContainer, navigator: Navigator, title: SeerrTitle, canRequest: Boolean): List<MenuAction> = buildList {
	if (canRequest) {
		add(
			if (title.kind == SeerrKind.Movie) {
				MenuAction(R.drawable.ic_download, "Download") { download(container, title) }
			} else {
				MenuAction(R.drawable.ic_download, "Download…") { navigator.openDiscover(title.kind, title.tmdbId, title.name, title.year, asks = true) }
			},
		)
	}
	if (container.browse.source.accountToken != null) {
		add(MenuAction(R.drawable.ic_bookmark, "Add to Watchlist") { addToWatchlist(container, title) })
	}
	// A series is watched by its episodes, which only its page can tell apart.
	if (title.kind == SeerrKind.Movie) {
		add(MenuAction(R.drawable.ic_check_circle, "Mark watched") { mark(container, title, DiscoverMark.Reason.Watched, "Marked ${title.name} watched") })
	}
	add(MenuAction(R.drawable.ic_thumb_down, "Not interested") { mark(container, title, DiscoverMark.Reason.NotInterested, "Not interested in ${title.name}") })
}

private fun download(container: AppContainer, title: SeerrTitle) {
	container.scope.launch {
		val message = try {
			container.seerr.request(title.kind, title.tmdbId, emptySet(), is4K = false)
			container.requestWatch.check(listOf(RequestSubject(title.kind, title.tmdbId)))
			"Requested ${title.name}"
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			if (SeerrText.alreadyRequested(e)) "${title.name} is already requested" else "Couldn't request ${title.name}. ${SeerrText.failure(e)}"
		}
		container.toasts.show(message)
	}
}

private fun addToWatchlist(container: AppContainer, title: SeerrTitle) {
	container.scope.launch {
		val guid = try {
			container.browse.source.onAccount { token -> findInCatalogue(token, title.kind, title.tmdbId) }
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			null
		}
		if (guid == null) container.toasts.show("Couldn't add ${title.name} to the Watchlist") else ItemActions(container.browse).setWatchlisted(true, guid) {}
	}
}

private fun mark(container: AppContainer, title: SeerrTitle, reason: DiscoverMark.Reason, message: String) {
	container.scope.launch {
		container.feedback.mark(title, reason)
		container.toasts.show(message, undo = { container.scope.launch { container.feedback.undo(title) } })
	}
}
