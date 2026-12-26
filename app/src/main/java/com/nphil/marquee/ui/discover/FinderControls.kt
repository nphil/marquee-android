package com.nphil.marquee.ui.discover

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nphil.marquee.R
import com.nphil.marquee.core.DiscoverChoice
import com.nphil.marquee.core.DiscoverSort
import com.nphil.marquee.core.SectionQuery
import com.nphil.marquee.core.SeerrKind
import com.nphil.marquee.discover.DiscoverFound
import com.nphil.marquee.discover.FinderModel
import com.nphil.marquee.discover.FinderPlace
import com.nphil.marquee.discover.TitleCount
import com.nphil.marquee.ui.components.AppMenu
import com.nphil.marquee.ui.components.MenuChoice
import com.nphil.marquee.ui.components.TextAction
import com.nphil.marquee.ui.shell.WIDE_WIDTH_DP
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** The tags of what finds titles, for tests that drive it. */
object FinderTags {
	const val Search = "finder.search"
	const val Refine = "finder.refine"
	const val Moods = "finder.moods"
	const val Panel = "finder.panel"
	const val Clear = "finder.clear"
	const val Kind = "finder.kind"
	const val Count = "finder.count"
	const val Sort = "finder.sort"
	const val Results = "finder.results"
	const val ShowAll = "finder.showAll"
	const val More = "finder.more"
}

internal val SeerrKind.plural: String get() = if (this == SeerrKind.Movie) "Movies" else "TV Shows"

/** "1 title", "12+ titles". */
internal fun titles(count: TitleCount): String = "$count ${if (count.value == 1 && !count.atLeast) "title" else "titles"}"

/** Whether the window has a tablet's room, where panels open beside the results instead of over them. */
@Composable
internal fun isWideWindow(): Boolean = LocalConfiguration.current.screenWidthDp >= WIDE_WIDTH_DP

private enum class Panel { Closed, Refine, Moods }

/**
 * Search, Refine and Moods as one group at the top right of every page that finds titles. A dot says which of them
 * narrows the list. Without [canFind] only Search is offered.
 */
@Composable
internal fun FinderGroup(finder: FinderModel, onSearch: () -> Unit, modifier: Modifier = Modifier, canFind: Boolean = true) {
	val choice by finder.choice.collectAsStateWithLifecycle()
	var open by rememberSaveable { mutableStateOf(Panel.Closed) }
	val close = { open = Panel.Closed }
	val wide = isWideWindow()
	Box(modifier.padding(end = Space.s2)) {
		Surface(shape = CircleShape, color = lucent.sheet, contentColor = lucent.ink) {
			Row {
				GroupButton(R.drawable.ic_search, "Search", FinderTags.Search, null, onSearch)
				if (canFind) {
					GroupButton(R.drawable.ic_tune, "Refine", FinderTags.Refine, choice.refineIsActive) { open = Panel.Refine }
					GroupButton(R.drawable.ic_auto_awesome, "Moods", FinderTags.Moods, choice.mood != null) { open = Panel.Moods }
				}
			}
		}
		val scroll = rememberScrollState()
		val below = DpOffset(0.dp, Space.s2)
		if (wide) {
			var page by rememberSaveable { mutableStateOf(RefinePage.Main) }
			LaunchedEffect(page) { scroll.scrollTo(0) }
			AppMenu(open == Panel.Refine, { close(); page = RefinePage.Main }, Modifier.width(PanelWidth).testTag(FinderTags.Panel), below, scroll) {
				RefineContent(finder, page, onPage = { page = it }, Modifier.size(PanelWidth, ListHeight))
			}
		}
		AppMenu(open == Panel.Moods, close, Modifier.width(MoodsWidth).testTag(FinderTags.Panel), below) {
			Moods(finder, choice, close)
		}
	}
	if (!wide && open == Panel.Refine) RefineSheet(finder, close)
}

private val PanelWidth = 336.dp
private val MoodsWidth = 264.dp

/** A menu asks its content for its own size, which a list that lays out only what shows cannot give. */
private val ListHeight = 320.dp

@Composable
private fun GroupButton(@DrawableRes icon: Int, name: String, tag: String, active: Boolean?, onClick: () -> Unit) {
	IconButton(
		onClick = onClick,
		modifier = Modifier.size(Size.target).testTag(tag).semantics { if (active != null) stateDescription = if (active) "On" else "Off" },
	) {
		Box {
			Icon(painterResource(icon), contentDescription = name, tint = if (active == true) lucent.accentText else lucent.ink)
			if (active == true) {
				Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(lucent.accent, CircleShape))
			}
		}
	}
}

/** Refine on a phone: the lower half, so the titles behind it change with every choice. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefineSheet(finder: FinderModel, onDismiss: () -> Unit) {
	var page by rememberSaveable { mutableStateOf(RefinePage.Main) }
	val scroll = rememberScrollState()
	LaunchedEffect(page) { scroll.scrollTo(0) }
	ModalBottomSheet(
		onDismissRequest = onDismiss,
		sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
		containerColor = lucent.panel,
		contentColor = lucent.ink,
		scrimColor = Color.Transparent,
	) {
		RefineScroll(scroll, Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * SHEET_SHARE).dp).testTag(FinderTags.Panel)) {
			RefineContent(finder, page, onPage = { page = it }, Modifier.fillMaxWidth().height(ListHeight))
		}
	}
}

private const val SHEET_SHARE = 0.48f

/** The moods by family; picking the one that is on lets it go. */
@Composable
private fun Moods(finder: FinderModel, choice: DiscoverChoice, onPicked: () -> Unit) {
	val catalogue by finder.catalogue.collectAsStateWithLifecycle()
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	val families = catalogue?.moods.orEmpty().map { family ->
		// A mood that rests on themes alone finds nothing by the library's own tags.
		family.title to family.moods.filter { seerr || it.narrows(choice.kind) }
	}.filter { it.second.isNotEmpty() }
	families.forEachIndexed { index, (title, moods) ->
		if (index > 0) HorizontalDivider(color = lucent.edge)
		Text(
			title,
			style = MaterialTheme.typography.labelLarge,
			color = lucent.ink2,
			modifier = Modifier.padding(horizontal = Space.s3, vertical = Space.s2).semantics { heading() },
		)
		for (mood in moods) {
			val chosen = choice.mood?.name == mood.name
			MenuChoice(mood.name, chosen, onClick = {
				onPicked()
				finder.change { it.copy(mood = if (chosen) null else mood) }
			})
		}
	}
}

/** What was picked, one removable chip each. It takes room only while something is picked. */
@Composable
internal fun ChoiceChips(finder: FinderModel, modifier: Modifier = Modifier) {
	val choice by finder.choice.collectAsStateWithLifecycle()
	val chips = finder.chips(choice)
	// The chips that go stay to be faded out.
	var shown by remember { mutableStateOf(chips) }
	if (chips.isNotEmpty()) shown = chips
	val spatial = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
	AnimatedVisibility(
		visible = chips.isNotEmpty(),
		modifier = modifier,
		enter = fadeIn(spatial) + expandVertically(MaterialTheme.motionScheme.defaultEffectsSpec(), expandFrom = Alignment.Top),
		exit = fadeOut(spatial) + shrinkVertically(MaterialTheme.motionScheme.defaultEffectsSpec(), shrinkTowards = Alignment.Top),
	) {
		Row(Modifier.fillMaxWidth().padding(end = Space.s2), verticalAlignment = Alignment.CenterVertically) {
			Row(
				modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).padding(start = Space.inset, end = Space.s2),
				horizontalArrangement = Arrangement.spacedBy(Space.s2),
			) {
				for (chip in shown) {
					InputChip(
						selected = true,
						onClick = { finder.change { it.without(chip.part) } },
						label = { Text(chip.title, maxLines = 1) },
						modifier = Modifier.semantics { contentDescription = "Remove ${chip.title}" },
						trailingIcon = {
							Icon(painterResource(R.drawable.ic_close), contentDescription = null, modifier = Modifier.size(InputChipDefaults.IconSize))
						},
					)
				}
			}
			TextAction("Clear all", finder::clear, Modifier.testTag(FinderTags.Clear))
		}
	}
}

/** The line over the results: what is listed and how many, and their order at the end. */
@Composable
internal fun ResultsBar(finder: FinderModel, found: DiscoverFound, modifier: Modifier = Modifier) {
	val choice by finder.choice.collectAsStateWithLifecycle()
	Row(
		modifier = modifier.fillMaxWidth().padding(start = Space.inset - Space.s2, end = Space.s2).heightIn(min = Size.target),
		verticalAlignment = Alignment.CenterVertically,
	) {
		// Trending mixes movies and TV shows, so it has no kind to choose until something narrows it.
		val seerr by finder.seerr.collectAsStateWithLifecycle()
		if (finder.place.kind == null && finder.sortsDiscover(choice, seerr) != null) KindMenu(choice.kind, finder::choose)
		CountText(found, finder.place, Modifier.weight(1f).padding(horizontal = Space.s2))
		FinderSortMenu(finder)
	}
}

/** The count of the list below; the last one stays while the next is read, so nothing blinks. */
@Composable
internal fun CountText(found: DiscoverFound, place: FinderPlace, modifier: Modifier = Modifier) {
	val now = if (place == FinderPlace.Discover) found.moreCount?.let(::titles) else found.ownedCount?.let { "$it in your library" }
	var last by remember { mutableStateOf("") }
	if (now != null) last = now
	Text(
		if (found.isLoading) last else now.orEmpty(),
		style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
		color = lucent.ink2,
		maxLines = 1,
		overflow = TextOverflow.Ellipsis,
		modifier = modifier.testTag(FinderTags.Count),
	)
}

/** A word that opens a menu of the others: the control reads as what is chosen now. With an [icon] it is that instead, and the word is only spoken. */
@Composable
internal fun WordMenu(text: String, label: String, tag: String, @DrawableRes icon: Int? = null, menu: @Composable (close: () -> Unit) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Box {
		Row(
			modifier = Modifier
				.clip(RoundedCornerShape(Radius.control))
				.clickable(role = Role.DropdownList, onClickLabel = label) { open = true }
				.heightIn(min = Size.target)
				.widthIn(min = Size.target)
				.padding(horizontal = if (icon == null) Space.s2 else 0.dp)
				.testTag(tag),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = if (icon == null) Arrangement.spacedBy(Space.s1) else Arrangement.Center,
		) {
			if (icon != null) {
				Icon(painterResource(icon), contentDescription = text, tint = lucent.ink2)
				return@Row
			}
			Text(text, style = MaterialTheme.typography.labelLarge, color = lucent.ink, maxLines = 1)
			Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = lucent.ink2, modifier = Modifier.size(20.dp))
		}
		AppMenu(open, { open = false }) { menu { open = false } }
	}
}

@Composable
private fun KindMenu(kind: SeerrKind, onChoose: (SeerrKind) -> Unit) {
	WordMenu(kind.plural, "Choose movies or TV shows", FinderTags.Kind) { close ->
		for (other in SeerrKind.entries) {
			MenuChoice(other.plural, other == kind, onClick = {
				close()
				onChoose(other)
			}, icon = if (other == SeerrKind.Movie) R.drawable.ic_movie else R.drawable.ic_tv)
		}
	}
}

/**
 * The order of the results. Discover, and a choice the library cannot narrow, are ordered by Seerr. [compact] leaves the
 * word out, for a row it has to share.
 */
@Composable
internal fun FinderSortMenu(finder: FinderModel, compact: Boolean = false) {
	val choice by finder.choice.collectAsStateWithLifecycle()
	val seerr by finder.seerr.collectAsStateWithLifecycle()
	val sort by finder.sort.collectAsStateWithLifecycle()
	val order by finder.order.collectAsStateWithLifecycle()
	val icon = if (compact) R.drawable.ic_swap_vert else null
	when (finder.sortsDiscover(choice, seerr)) {
		null -> Unit
		true -> WordMenu(sort.title, "Choose the order", FinderTags.Sort, icon) { close ->
			for (other in DiscoverSort.entries) {
				MenuChoice(other.title, other == sort, onClick = {
					close()
					finder.sortBy(other)
				})
			}
		}
		false -> WordMenu(order.sort.title, "Choose the order", FinderTags.Sort, icon) { close ->
			for (field in SectionQuery.Sort.entries) {
				MenuChoice(field.title, field == order.sort, icon = field.icon(), onClick = {
					close()
					finder.sortBy(field)
				})
			}
			order.sort.orders?.let { orders ->
				HorizontalDivider(color = lucent.edge)
				MenuChoice(orders.first, !order.reversed, icon = R.drawable.ic_arrow_downward, onClick = {
					close()
					finder.order(false)
				})
				MenuChoice(orders.reversed, order.reversed, icon = R.drawable.ic_arrow_upward, onClick = {
					close()
					finder.order(true)
				})
			}
		}
	}
}

@DrawableRes
private fun SectionQuery.Sort.icon(): Int = when (this) {
	SectionQuery.Sort.Title -> R.drawable.ic_match_case
	SectionQuery.Sort.RecentlyAdded -> R.drawable.ic_calendar_add_on
	SectionQuery.Sort.ReleaseDate -> R.drawable.ic_calendar_month
	SectionQuery.Sort.Rating -> R.drawable.ic_star
	SectionQuery.Sort.AudienceRating -> R.drawable.ic_group
	SectionQuery.Sort.RecentlyWatched -> R.drawable.ic_schedule
	SectionQuery.Sort.Plays -> R.drawable.ic_play_circle
	SectionQuery.Sort.Random -> R.drawable.ic_shuffle
}
