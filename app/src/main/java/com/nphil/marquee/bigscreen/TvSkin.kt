package com.nphil.marquee.bigscreen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.ui.theme.Radius

/**
 * The TV's Material You skin: buttons, chips, tiles and the options panel take their colours from
 * [MaterialTheme.colorScheme], which follows the active Lucent theme (or the wallpaper scheme) live.
 * Every TV control draws through these pieces; pages supply content and focus, never colours.
 */
internal enum class TvTone {
	/** The page's primary action. */
	Filled,
	/** A secondary action. */
	Tonal,
	/** A list row or chip on a surface: quiet until focused. */
	Quiet,
}

/** Focus eases in and out over fixed durations, so the motion is the same at 60 and 120 Hz. */
private val focusIn = tween<Float>(220, easing = LinearOutSlowInEasing)
private val focusOut = tween<Float>(160, easing = FastOutLinearInEasing)
private val colorIn = tween<Color>(220, easing = LinearOutSlowInEasing)
private val colorOut = tween<Color>(160, easing = FastOutLinearInEasing)

internal val TvButtonShape: Shape = CircleShape
internal val TvRowShape: Shape get() = RoundedCornerShape(Radius.row)
internal val TvPanelShape = RoundedCornerShape(topStart = Radius.sheet, bottomStart = Radius.sheet)

/** A control's colours for [tone], eased between rest and [focused]. */
@Composable
internal fun tvContainer(tone: TvTone, focused: Boolean): Color {
	val scheme = MaterialTheme.colorScheme
	val rest = when (tone) {
		TvTone.Filled -> scheme.primary
		TvTone.Tonal -> scheme.secondaryContainer
		TvTone.Quiet -> scheme.surfaceContainerHigh
	}
	val lit = when (tone) {
		TvTone.Filled -> lerp(scheme.primary, scheme.onPrimary, 0.16f)
		TvTone.Tonal, TvTone.Quiet -> scheme.primary
	}
	return animateColorAsState(if (focused) lit else rest, if (focused) colorIn else colorOut, label = "tv container").value
}

@Composable
internal fun tvContent(tone: TvTone, focused: Boolean): Color {
	val scheme = MaterialTheme.colorScheme
	val rest = when (tone) {
		TvTone.Filled -> scheme.onPrimary
		TvTone.Tonal -> scheme.onSecondaryContainer
		TvTone.Quiet -> scheme.onSurface
	}
	return animateColorAsState(if (focused) scheme.onPrimary else rest, if (focused) colorIn else colorOut, label = "tv content").value
}

/** The focus ring and lift every focused control shares. */
@Composable
private fun Modifier.tvFocus(focused: Boolean, shape: Shape, scaleTo: Float): Modifier {
	val progress = animateFloatAsState(if (focused) 1f else 0f, if (focused) focusIn else focusOut, label = "tv focus").value
	val ring = MaterialTheme.colorScheme.onSurface.copy(alpha = progress)
	return graphicsLayer { val s = 1f + (scaleTo - 1f) * progress; scaleX = s; scaleY = s }
		.then(if (progress > 0f) Modifier.border(BorderStroke(2.dp, ring), shape) else Modifier)
}

/** The surface of a button or chip of [tone]; the caller adds size, input and content in [tvContent]'s colour. */
@Composable
internal fun Modifier.tvButton(tone: TvTone, focused: Boolean, shape: Shape = TvButtonShape, scaleTo: Float = 1.04f): Modifier =
	tvFocus(focused, shape, scaleTo).clip(shape).background(tvContainer(tone, focused))

/** What a tile is: a poster over artwork, a secondary control, or the page's primary action. */
internal enum class TvTileKind { Poster, Control, Primary }

/** A poster or control tile: a row-radius surface, ringed when selected. Controls take the button tones. */
@Composable
internal fun Modifier.tvTile(kind: TvTileKind, selected: Boolean): Modifier {
	val scheme = MaterialTheme.colorScheme
	val shape = TvRowShape
	val ringColor = if (kind == TvTileKind.Primary) scheme.onSurface else scheme.primary
	val ring = animateColorAsState(if (selected) ringColor else Color.Transparent, if (selected) colorIn else colorOut, label = "tv tile ring").value
	val target = when (kind) {
		TvTileKind.Primary -> if (selected) lerp(scheme.primary, scheme.onPrimary, 0.16f) else scheme.primary
		TvTileKind.Control -> if (selected) lerp(scheme.secondaryContainer, scheme.primary, 0.35f) else scheme.secondaryContainer
		TvTileKind.Poster -> if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh
	}
	val fill = animateColorAsState(target, if (selected) colorIn else colorOut, label = "tv tile").value
	return clip(shape).border(2.dp, ring, shape).background(fill)
}

/** The glyph and label colour on a tile of [kind]. */
@Composable
internal fun tvTileContent(kind: TvTileKind): Color = with(MaterialTheme.colorScheme) {
	when (kind) { TvTileKind.Primary -> onPrimary; TvTileKind.Control -> onSecondaryContainer; TvTileKind.Poster -> onSurface }
}

/** The options panel's backing. */
@Composable
internal fun Modifier.tvPanel(): Modifier = clip(TvPanelShape).background(MaterialTheme.colorScheme.surfaceContainer)

/** The strip that holds the page's chips. */
@Composable
internal fun Modifier.tvStrip(): Modifier = clip(TvButtonShape).background(MaterialTheme.colorScheme.surfaceContainer)
