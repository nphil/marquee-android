package com.nphil.marquee.ui.player

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.MRayPerson
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.core.posterPath
import com.nphil.marquee.core.posterTitle
import com.nphil.marquee.ui.components.PosterCard
import com.nphil.marquee.ui.components.posterHeight
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** How far down a sheet is pulled before letting go puts it away, and how many times that a second a flick is. */
private val SHEET_PULL = 96.dp
private const val SHEET_FLICK = 8f

/** A phone on its side with less height than this has smaller posters at large text, so they fit whole. */
private const val SMALL_PHONE = 360f

/**
 * Who someone on screen is and what else the owner's libraries have them in: a card beside the picture, or a sheet from
 * the bottom of an upright screen. It is a page of the app over the player, so it takes the app's theme.
 */
@Composable
internal fun MRayPersonCard(
	person: MRayPerson,
	show: String?,
	frame: MRayFrame,
	titlesOf: suspend (MRayPerson) -> List<PlexItem>,
	onClose: () -> Unit,
	onTitle: (String) -> Unit,
	onSeeAll: () -> Unit,
	modifier: Modifier = Modifier,
) {
	var titles by remember(person.id) { mutableStateOf<List<PlexItem>?>(if (person.personId == null) emptyList() else null) }
	LaunchedEffect(person.id) {
		if (person.personId != null) titles = titlesOf(person)
	}
	val shape = if (frame.upright) RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet) else RoundedCornerShape(Radius.sheet)
	val compact = !frame.tablet && !frame.upright
	// A phone on its side has no height for a line under each poster at large text; the poster's own lettering names it.
	val tight = compact && LocalDensity.current.fontScale >= LARGE_TEXT
	val found = titles
	var pulled by remember(person.id) { mutableFloatStateOf(0f) }
	val pull = rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) }
	val far = with(LocalDensity.current) { SHEET_PULL.toPx() }
	Column(
		modifier
			.graphicsLayer { translationY = pulled }
			.clip(shape)
			.background(lucent.canvas)
			.border(1.dp, lucent.edge, shape)
			// Takes the touches between its parts, which would otherwise reach the area that closes it.
			.pointerInput(Unit) {}
			.semantics { paneTitle = person.name }
			.verticalScroll(rememberScrollState())
			.padding(top = Space.s4, bottom = if (frame.upright) (frame.window.height - frame.safe.bottom + Space.s4.value).dp else Space.s4),
		verticalArrangement = Arrangement.spacedBy(if (compact) Space.s2 else Space.s3),
	) {
		Row(
			Modifier
				// A sheet is pulled down to put it away, as elsewhere on Android.
				.draggable(pull, Orientation.Vertical, enabled = frame.upright, onDragStopped = { speed ->
					if (pulled > far || speed > far * SHEET_FLICK) onClose() else animate(pulled, 0f, animationSpec = glide()) { at, _ -> pulled = at }
				})
				.padding(start = Space.s4, end = Space.s2),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s4),
		) {
			Headshot(person, if (frame.upright) 80.dp else if (frame.tablet) 112.dp else 64.dp, fill = lucent.trackOff, ink = lucent.ink2)
			Column(Modifier.weight(1f)) {
				Text(person.name, style = if (tight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, color = lucent.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
				val part = listOfNotNull(person.character, show).joinToString(" · ")
				if (part.isNotEmpty()) Text(part, style = MaterialTheme.typography.labelMedium, color = lucent.ink2, maxLines = if (tight) 1 else 2, overflow = TextOverflow.Ellipsis)
			}
			IconButton(onClick = onClose, colors = IconButtonDefaults.iconButtonColors(containerColor = lucent.glassRaised, contentColor = lucent.ink)) {
				Icon(painterResource(R.drawable.ic_close), contentDescription = "Close")
			}
		}
		when {
			found == null -> Box(Modifier.fillMaxWidth().heightIn(min = 160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = lucent.accent) }
			found.isEmpty() -> {
				Text(
					"Nothing else in your libraries.", style = MaterialTheme.typography.bodyMedium, color = lucent.ink2,
					modifier = Modifier.padding(horizontal = Space.s4, vertical = Space.s3),
				)
				// Someone the libraries have in nothing else still has a page: who they are, their photos and other titles.
				if (person.tmdbId != null) Button(
					onClick = onSeeAll, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.s4).heightIn(min = 48.dp),
				) { Text("More about ${person.firstName}") }
			}
			else -> {
				Row(Modifier.padding(start = Space.s4, end = Space.s2), verticalAlignment = Alignment.CenterVertically) {
					Text(
						"Also in your libraries", style = MaterialTheme.typography.titleMedium, color = lucent.ink,
						modifier = Modifier.weight(1f).semantics { heading() },
					)
					if (compact) TextButton(onClick = onSeeAll) { Text("See all", color = lucent.accentText) }
				}
				BoxWithConstraints {
					// Whole posters and half of the next, so it shows that the row goes on.
					val wanted = if (!compact) 120f else if (tight && frame.safe.height < SMALL_PHONE) 72f else 96f
					val gap = Space.s3.value
					val room = maxWidth.value - Space.s4.value
					val whole = ((room + gap) / (wanted + gap)).toInt().coerceAtLeast(1)
					val width = if (found.size <= whole) wanted else (room - whole * gap) / (whole + 0.5f)
					LazyRow(
						contentPadding = PaddingValues(horizontal = Space.s4),
						horizontalArrangement = Arrangement.spacedBy(Space.s3),
						modifier = Modifier.heightIn(min = posterHeight(width.dp)),
					) {
						items(found, key = { it.ratingKey }) { item ->
							PosterCard(title = item.posterTitle, artPath = item.posterPath, width = width.dp, showsTitle = !tight, onClick = { onTitle(item.ratingKey) })
						}
					}
				}
				if (!compact) Button(
					onClick = onSeeAll, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.s4).height(48.dp),
				) { Text("See all titles") }
			}
		}
	}
}
