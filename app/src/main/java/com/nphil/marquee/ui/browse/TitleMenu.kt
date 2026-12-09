package com.nphil.marquee.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.nphil.marquee.R
import com.nphil.marquee.browse.ItemActions
import com.nphil.marquee.container
import com.nphil.marquee.core.MediaType
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.ui.LocalNavigator

/**
 * What a long press on a title tile offers, the same on every surface: where the title and its parents open, then its
 * watched state, then the surface's own [extras] (Remove from Continue Watching, Remove from Watchlist).
 * [goTo] opens the page with a rating key; [mark] sets the watched state, or is null where the title cannot be marked.
 */
class TitleMenu(
	val goTo: (String) -> Unit,
	val mark: ((watched: Boolean) -> Unit)?,
	val extras: List<MenuAction> = emptyList(),
)

/** Only these kinds of title have a menu. */
fun PlexItem.hasTitleMenu(): Boolean = when (type) {
	MediaType.Episode, MediaType.Season, MediaType.Show, MediaType.Movie -> true
	else -> false
}

/** The menu's lines for [item], named for where each goes. */
fun titleMenuActions(item: PlexItem, menu: TitleMenu): List<MenuAction> {
	if (!item.hasTitleMenu()) return emptyList()
	val goTo = menu.goTo
	val noun = when (item.type) {
		MediaType.Season -> "Season "
		MediaType.Show -> "Show "
		else -> ""
	}
	return buildList {
		when (item.type) {
			MediaType.Episode -> {
				add(MenuAction(R.drawable.ic_info, "Go to Episode") { goTo(item.ratingKey) })
				item.parentRatingKey?.let { add(MenuAction(R.drawable.ic_info, "Go to Season") { goTo(it) }) }
				item.grandparentRatingKey?.let { add(MenuAction(R.drawable.ic_tv, "Go to Show") { goTo(it) }) }
			}
			MediaType.Season -> {
				add(MenuAction(R.drawable.ic_info, "Go to Season") { goTo(item.ratingKey) })
				item.parentRatingKey?.let { add(MenuAction(R.drawable.ic_tv, "Go to Show") { goTo(it) }) }
			}
			MediaType.Show -> add(MenuAction(R.drawable.ic_tv, "Go to Show") { goTo(item.ratingKey) })
			else -> add(MenuAction(R.drawable.ic_movie, "Go to Movie") { goTo(item.ratingKey) })
		}
		menu.mark?.let { mark ->
			if (item.isWatched) {
				add(MenuAction(R.drawable.ic_radio_button_unchecked, "Mark ${noun}Unwatched") { mark(false) })
			} else {
				add(MenuAction(R.drawable.ic_check_circle, "Mark ${noun}Watched") { mark(true) })
			}
		}
		addAll(menu.extras)
	}
}

/**
 * The menu a tile gets by default: pages open through the navigator and the watched state goes to the server. A surface
 * that shows the change itself passes [mark]; [markable] false (a catalogue title the server may not hold) leaves marking out.
 */
@Composable
fun rememberTitleMenu(
	item: PlexItem,
	goTo: ((String) -> Unit)? = null,
	mark: ((Boolean) -> Unit)? = null,
	markable: Boolean = true,
	extras: List<MenuAction> = emptyList(),
): TitleMenu {
	val navigator = LocalNavigator.current
	val env = LocalContext.current.container.browse
	val actions = remember(env) { ItemActions(env) }
	return TitleMenu(
		goTo = goTo ?: { key: String -> if (navigator != null) navigator.openItem(key) },
		mark = if (!markable) null else mark ?: { watched: Boolean -> actions.setWatched(watched, item) {} },
		extras = extras,
	)
}

/** [content] with the long press that opens [item]'s menu; [content] gets the long-press handler and its label, null where the title has no menu. */
@Composable
fun TitleMenuBox(
	item: PlexItem,
	menu: TitleMenu,
	modifier: Modifier = Modifier,
	content: @Composable (onLongClick: (() -> Unit)?, label: String?) -> Unit,
) {
	var open by remember { mutableStateOf(false) }
	val has = item.hasTitleMenu()
	Box(modifier) {
		content(if (has) ({ open = true }) else null, if (has) "More options" else null)
		if (open) {
			ActionMenu(expanded = true, onDismiss = { open = false }, actions = titleMenuActions(item, menu))
		}
	}
}
