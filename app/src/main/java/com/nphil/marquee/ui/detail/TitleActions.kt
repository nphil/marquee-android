package com.nphil.marquee.ui.detail

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.RequestReport
import com.nphil.marquee.core.RequestState
import com.nphil.marquee.core.SeerrDetails
import com.nphil.marquee.core.Watchlist
import com.nphil.marquee.ui.browse.ActionMenu
import com.nphil.marquee.ui.browse.MenuAction
import com.nphil.marquee.ui.components.ErrorLine
import com.nphil.marquee.ui.downloads.DownloadAction
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** What the page's buttons and More menu can do right now. */
internal class TitleActions(
	val detail: DetailState,
	val seerr: TitleDiscovery.State,
	/** What Play plays; null when nothing plays from this page. */
	val target: PlexItem?,
	/** Whether Radarr or Sonarr is set up, so a copy is known to be looked for. */
	val searches: Boolean,
	/** The seasons picked for the next download; empty for every one that can be asked for. */
	val picked: Set<Int>,
	val onPick: (Set<Int>) -> Unit,
	val onRequest: (is4K: Boolean) -> Unit,
	val onAnotherCopy: () -> Unit,
	val onAskSeerr: () -> Unit,
	val onPlay: (fromStart: Boolean) -> Unit,
	val onWatched: () -> Unit,
	val onWatchlist: () -> Unit,
	val onTrailer: (() -> Unit)?,
	val onTracks: () -> Unit,
	val onRecord: (() -> Unit)?,
	val onShare: () -> Unit,
	/** Keeping a copy on this device. */
	val save: DownloadAction?,
	val onDeleteVersion: () -> Unit,
	val onDelete: () -> Unit,
) {
	val page: SeerrDetails? = seerr.title?.page

	/** What is on its way, of a title the server has only what is still missing. */
	val underway: RequestReport? = seerr.underway?.takeUnless { detail.onServer && it.state == RequestState.Available }

	/** Whether a series has seasons to ask for besides what is there or on its way; they get their own section. */
	val offersMore: Boolean =
		(detail.onServer || underway != null) && page != null && page.canRequest && page.seasonChoices(is4K = false).any { it.requestable }

	/** The bright button asks for 4K where that is all that is left to ask for. */
	val asks4K: Boolean = page != null && !page.canRequest
}

/** The page's main button with the round ones beside it, and what belongs to them. [width] is the column's. */
@Composable
internal fun ActionBlock(actions: TitleActions, width: Dp, bleed: Dp) {
	var open by rememberSaveable { mutableStateOf(false) }
	val underway = actions.underway
	val status: @Composable () -> Unit = {
		if (underway != null) {
			StatusDetails(underway, actions.page?.status, actions.searches, open, actions.seerr.sending, width, actions.onAnotherCopy)
		}
	}
	Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
		if (actions.detail.onServer) {
			val target = actions.target
			ButtonRow(
				actions, width, mainRoom(target?.let(::playLabel).orEmpty()),
				main = if (target == null) null else ({ Main -> MainButton(R.drawable.ic_play_arrow, playLabel(target), { actions.onPlay(false) }, Main) }),
			)
			val item = actions.detail.item
			if (target != null && item != null) {
				playLine(target, item)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = lucent.ink2) }
			}
			if (underway != null) {
				StatusButton(underway, open, { open = !open }, Modifier.fillMaxWidth())
				status()
			}
			actions.page?.status4K?.takeIf { it.isOpen && it.badge?.name != "available" }?.let {
				Text("In 4K: ${(it.badge?.title ?: "Requested").lowercase()}", style = MaterialTheme.typography.bodyMedium, color = lucent.ink2)
			}
		} else {
			ElsewhereActions(actions, underway, width, bleed, { Main -> StatusButton(underway!!, open, { open = !open }, Main) }, status)
		}
		actions.seerr.refusal?.let { ErrorLine(it) }
	}
}

/** The buttons of a title the server does not have: how its download stands, or what it takes to ask for it. */
@Composable
private fun ElsewhereActions(
	actions: TitleActions,
	underway: RequestReport?,
	width: Dp,
	bleed: Dp,
	statusButton: @Composable (Modifier) -> Unit,
	status: @Composable () -> Unit,
) {
	val seerr = actions.seerr
	val page = actions.page
	when {
		// What the button will say is on its way; it already has its place.
		seerr.isExpected || (seerr.isAvailable && !actions.detail.awaitsPlex) ->
			ButtonRow(actions, width, statusRoom()) { main -> Box(main.height(Size.target).clip(CircleShape).background(lucent.trackOff)) }
		underway != null -> {
			ButtonRow(actions, width, statusRoom(), statusButton)
			status()
			// Radarr and Sonarr can tell of the download while Seerr, which has the page, does not answer.
			seerr.failure?.takeIf { page == null }?.let {
				Message(it)
				RetryButton(actions.onAskSeerr)
			}
		}
		page != null && page.canRequestAny -> {
			if (page.status?.badge?.name == "declined") Message("The last request was declined")
			SeasonPicks(page.seasonChoices(actions.asks4K), actions.picked, actions.onPick, bleed, page.partialRequests)
			val label = page.requestLabel ?: "Download"
			ButtonRow(actions, width, mainRoom(label)) { main ->
				MainButton(R.drawable.ic_download, label, { actions.onRequest(actions.asks4K) }, main, enabled = !seerr.sending)
			}
			if (page.watchlistAddRequests && actions.detail.watchlisted == false) Message("Adding it to the Watchlist downloads it too.")
		}
		else -> {
			val failure = seerr.failure
			Message(
				when {
					failure != null -> failure
					page == null -> "Not on your servers"
					page.status?.badge?.name == "blocklisted" -> "Blocked in Seerr"
					else -> "This account may not download titles in Seerr"
				},
			)
			ButtonRow(
				actions, width, mainRoom("Try Again"),
				main = if (failure == null) null else ({ main -> RetryButton(actions.onAskSeerr, main) }),
			)
		}
	}
}

@Composable
private fun RetryButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
	FilledTonalButton(onClick, modifier.heightIn(min = Size.target)) { Text("Try Again", style = MaterialTheme.typography.labelLarge) }

@Composable
private fun Message(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = lucent.ink2)

/** [main] with the round buttons beside it, or above them where it would not get the [room] its words need. */
@Composable
private fun ButtonRow(actions: TitleActions, width: Dp, room: Dp, main: (@Composable (Modifier) -> Unit)?) {
	val detail = actions.detail
	val item = detail.item
	val menu = moreActions(actions)
	val bookmark = detail.watchlisted != null || detail.watchlistExpected
	val watched = item?.takeIf { detail.onServer }
	val count = listOf(bookmark, watched != null, actions.save != null, menu.isNotEmpty()).count { it }
	val beside = main != null && width - (Size.target + Space.s2) * count >= room
	if (main != null && !beside) main(Modifier.fillMaxWidth())
	if (count == 0 && !beside) return
	Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
		if (main != null && beside) main(Modifier.weight(1f))
		if (bookmark) {
			val listed = detail.watchlisted == true
			RoundAction(
				icon = if (listed) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
				label = if (listed) "Remove from Watchlist" else "Add to Watchlist",
				selected = listed,
				enabled = detail.watchlisted != null,
				onClick = actions.onWatchlist,
			)
		}
		if (watched != null) {
			RoundAction(
				icon = if (watched.isWatched) R.drawable.ic_check_circle_filled else R.drawable.ic_check_circle,
				label = if (watched.isWatched) "Mark unwatched" else "Mark watched",
				selected = watched.isWatched,
				onClick = actions.onWatched,
			)
		}
		actions.save?.let { RoundAction(it.icon, it.label, selected = it.selected, onClick = it.open) }
		if (menu.isNotEmpty()) MoreMenu(menu)
	}
}

/** What the main button takes with [label] whole: its edges and its icon beside the words. */
@Composable
private fun mainRoom(label: String): Dp = Space.s4 * 2 + 24.dp + Space.s2 + wordsWidth(label)

/** The same for a request's state. The longest one counts, so that the button keeps its place as the state changes. */
@Composable
private fun statusRoom(): Dp = Space.s4 + Space.s2 * 2 + 20.dp + 1.dp + Space.s3 * 2 + 20.dp + wordsWidth("Downloading")

@Composable
private fun wordsWidth(words: String): Dp {
	val measurer = rememberTextMeasurer()
	val style = MaterialTheme.typography.labelLarge
	val density = LocalDensity.current
	return remember(words, style, density) { with(density) { measurer.measure(words, style, maxLines = 1).size.width.toDp() + 1.dp } }
}

@Composable
private fun MoreMenu(menu: List<MenuAction>) {
	var open by remember { mutableStateOf(false) }
	Box {
		RoundAction(R.drawable.ic_more_horiz, "More", selected = false, onClick = { open = true })
		ActionMenu(open, { open = false }, menu)
	}
}

private fun moreActions(actions: TitleActions): List<MenuAction> = buildList {
	val state = actions.detail
	val item = state.item
	if (actions.target?.isResumable == true) add(MenuAction(R.drawable.ic_replay, "Play from Beginning") { actions.onPlay(true) })
	actions.onTrailer?.let { add(MenuAction(R.drawable.ic_play_arrow, "Play Trailer", onClick = it)) }
	actions.onRecord?.let { add(MenuAction(R.drawable.ic_tv, "Record on Live TV…", onClick = it)) }
	if (state.onServer && item?.media?.firstOrNull()?.parts?.firstOrNull()?.tracks != null) {
		add(MenuAction(R.drawable.ic_closed_caption, "Audio & Subtitles", onClick = actions.onTracks))
	}
	if (actions.page?.canRequest4K == true && (state.onServer || !actions.asks4K)) {
		add(MenuAction(R.drawable.ic_download, "Download in 4K") { actions.onRequest(true) })
	}
	if (Watchlist.shareUrl(state.guid ?: item?.guid) != null) add(MenuAction(R.drawable.ic_share, "Share", onClick = actions.onShare))
	if (item != null && state.onServer && state.info.allowsMediaDeletion) {
		if (item.media.size > 1 && (item.type == MediaType.Movie || item.type == MediaType.Episode)) {
			add(MenuAction(R.drawable.ic_delete, "Delete This Version…", destructive = true, actions.onDeleteVersion))
		}
		add(MenuAction(R.drawable.ic_delete, "Delete…", destructive = true, actions.onDelete))
	}
}

/** A 48 dp round glyph button: on the sheet at rest, on the accent's container when it is on. */
@Composable
private fun RoundAction(@DrawableRes icon: Int, label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
	Box(
		modifier = Modifier
			.size(Size.target)
			.clip(CircleShape)
			.background(if (selected) MaterialTheme.colorScheme.secondaryContainer else lucent.sheet)
			.border(1.dp, lucent.edge, CircleShape)
			.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
			.semantics { contentDescription = label },
		contentAlignment = Alignment.Center,
	) {
		Icon(
			painterResource(icon),
			contentDescription = null,
			tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else if (enabled) lucent.ink else lucent.ink3,
			modifier = Modifier.size(24.dp),
		)
	}
}
