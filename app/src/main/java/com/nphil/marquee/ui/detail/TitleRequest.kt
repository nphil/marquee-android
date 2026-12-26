package com.nphil.marquee.ui.detail

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.SeerrDetails
import com.nphil.marquee.core.SeerrSeason
import com.nphil.marquee.ui.components.SectionHeader
import com.nphil.marquee.ui.requests.badgeIcon
import com.nphil.marquee.ui.requests.badgeTint
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** The page's one bright button. */
@Composable
internal fun MainButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
	Row(
		modifier = modifier
			.heightIn(min = Size.target)
			.clip(CircleShape)
			.background(if (enabled) lucent.accent else lucent.trackOff)
			.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
			.padding(horizontal = Space.s4),
		horizontalArrangement = Arrangement.Center,
		verticalAlignment = Alignment.CenterVertically,
	) {
		val ink = if (enabled) lucent.accentInk else lucent.ink2
		Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(24.dp))
		Spacer(Modifier.width(Space.s2))
		Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

/**
 * Which seasons to download, "All" until one is tapped, and what the choice comes to. A season that is there or on its
 * way keeps its place with its mark. The row runs to the edges of the page, [bleed] past its column on both sides.
 */
@Composable
internal fun SeasonPicks(choices: List<SeerrSeason>, picked: Set<Int>, onPick: (Set<Int>) -> Unit, bleed: Dp, partial: Boolean) {
	val open = choices.filter { it.requestable }.mapTo(LinkedHashSet()) { it.number }
	if (open.isEmpty()) return
	Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
		if (partial && choices.size > 1) {
			Row(
				Modifier.bleeding(bleed).horizontalScroll(rememberScrollState()).padding(horizontal = bleed),
				horizontalArrangement = Arrangement.spacedBy(Space.s2),
			) {
				PickChip("All", "all", "All seasons", picked.isEmpty(), enabled = true, mark = null) { onPick(emptySet()) }
				choices.forEach { season ->
					val name = if (season.number == 0) "Specials" else "Season ${season.number}"
					PickChip(
						if (season.number == 0) name else season.number.toString(), season.number.toString(),
						listOfNotNull(name, season.badge?.title?.takeIf { !season.requestable }).joinToString(", "),
						season.number in picked, season.requestable, season.badge?.name?.takeIf { !season.requestable },
					) { onPick(TitleWords.toggled(picked, season.number, open)) }
				}
			}
		}
		Text(TitleWords.seasons(choices, picked), style = MaterialTheme.typography.bodyMedium, color = lucent.ink2)
	}
}

/** Wider than its column by [room] on both sides. */
private fun Modifier.bleeding(room: Dp) = layout { measurable, constraints ->
	val extra = room.roundToPx()
	val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra * 2))
	layout(placeable.width - extra * 2, placeable.height) { placeable.place(-extra, 0) }
}

@Composable
private fun PickChip(text: String, tag: String, spoken: String, chosen: Boolean, enabled: Boolean, mark: String?, onClick: () -> Unit) {
	val icon = mark?.let(::badgeIcon)
	FilterChip(
		selected = chosen,
		onClick = onClick,
		enabled = enabled,
		label = { Text(text, style = MaterialTheme.typography.labelLarge) },
		leadingIcon = if (icon == null) null else ({ Icon(painterResource(icon), contentDescription = null, tint = badgeTint(mark), modifier = Modifier.size(16.dp)) }),
		border = null,
		colors = FilterChipDefaults.filterChipColors(
			containerColor = lucent.glassRaised,
			labelColor = lucent.ink,
			disabledContainerColor = lucent.glassRaised,
			disabledLabelColor = lucent.ink2,
			selectedContainerColor = lucent.ink,
			selectedLabelColor = lucent.canvas,
		),
		modifier = Modifier.testTag("title.season.$tag").semantics { contentDescription = spoken },
	)
}

/** The seasons of a series that are not on the server yet, below what is there. */
@Composable
internal fun MoreSeasons(page: SeerrDetails, picked: Set<Int>, onPick: (Set<Int>) -> Unit, sending: Boolean, onDownload: () -> Unit) {
	Column(Modifier.fillMaxWidth().padding(top = Space.s6), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
		SectionHeader("More to download")
		Column(Modifier.padding(horizontal = Space.inset), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
			SeasonPicks(page.seasonChoices(is4K = false), picked, onPick, Space.inset, page.partialRequests)
			FilledTonalButton(
				onClick = onDownload, enabled = !sending, modifier = Modifier.heightIn(min = Size.target),
				contentPadding = PaddingValues(horizontal = Space.s5),
			) {
				Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(20.dp))
				Spacer(Modifier.width(Space.s2))
				Text("Download", style = MaterialTheme.typography.labelLarge)
			}
		}
	}
}
