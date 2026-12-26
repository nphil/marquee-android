package com.nphil.marquee.ui.player

import androidx.annotation.OptIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import com.nphil.marquee.data.SubtitleAnchor
import com.nphil.marquee.data.SubtitleLook

/** The room kept clear beside the lines, of the picture's width. */
private const val SIDE_MARGIN = 0.06f

/**
 * The subtitles over [picture], in dp of this view (all of it without one): text in the person's own [look], and
 * subtitles that are pictures as the file has them. [covered] is what a panel hides on the right; the text is centred
 * in the rest. With [controlsUp] the lowest line stands [clearance] above the bottom, clear of what is there. Nothing
 * is drawn while [cues] is empty, so no caption stays on the panel between lines.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun CaptionView(
	cues: List<Cue>,
	look: SubtitleLook,
	controlsUp: Boolean,
	modifier: Modifier = Modifier,
	picture: Rect? = null,
	covered: Dp = 0.dp,
	clearance: Dp = CHROME_BOTTOM_CLEARANCE,
) {
	val density = LocalDensity.current
	val safeBottom = with(density) { WindowInsets.safeDrawing.getBottom(density).toDp() }
	val lift by animateDpAsState(
		if (controlsUp) clearance + safeBottom else 0.dp,
		MaterialTheme.motionScheme.defaultSpatialSpec(),
		label = "caption lift",
	)
	val hidden by animateDpAsState(covered, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "caption room")
	if (cues.isEmpty()) return
	BoxWithConstraints(modifier) {
		val whole = Rect(0f, 0f, maxWidth.value, maxHeight.value)
		val film = picture ?: whole
		if (cues.any { it.bitmap != null }) {
			AndroidView(
				factory = { context -> SubtitleView(context) },
				update = { view -> view.setCues(cues.filter { it.bitmap != null }) },
				modifier = Modifier.within(film),
			)
		}
		val free = whole.copy(right = whole.right - hidden.value)
		val area = if (film.overlaps(free)) film.intersect(free) else free
		val distance = (look.edgeDistance * area.height / SUBTITLE_PICTURE).dp
		val height = with(density) { area.height.dp.toPx() }
		val margin = (area.width * SIDE_MARGIN).dp
		val bottom = maxOf(distance, lift - (whole.bottom - area.bottom).dp)
		Box(Modifier.within(area).absolutePadding(left = margin, top = distance, right = margin, bottom = bottom)) {
			for (band in CaptionBand.entries) {
				val shown = cues.filter { it.text != null && it.band(look) == band }
				if (shown.isNotEmpty()) Column(
					Modifier.fillMaxSize(),
					verticalArrangement = band.arrangement,
				) {
					for (cue in shown) Box(Modifier.fillMaxWidth(), contentAlignment = cue.side()) {
						SubtitleLine(cue.text!!, look, height)
					}
				}
			}
		}
	}
}

/** Exactly over [area], in dp. */
private fun Modifier.within(area: Rect) = absoluteOffset(area.left.dp, area.top.dp).size(area.width.dp, area.height.dp)

private enum class CaptionBand(val arrangement: Arrangement.Vertical) {
	Top(Arrangement.Top),
	Middle(Arrangement.Center),
	Bottom(Arrangement.Bottom),
}

/**
 * Where a line stands. One the file puts at the top or in the middle of the picture stays there; every other goes to
 * the look's edge, as files and decoders name the bottom for lines that have no place of their own.
 */
@OptIn(UnstableApi::class)
private fun Cue.band(look: SubtitleLook): CaptionBand = when {
	line == Cue.DIMEN_UNSET || lineType == Cue.LINE_TYPE_NUMBER && line < 0 -> null
	lineType == Cue.LINE_TYPE_NUMBER || line < 1f / 3 -> CaptionBand.Top
	line < 2f / 3 -> CaptionBand.Middle
	else -> null
} ?: if (look.anchor == SubtitleAnchor.Top) CaptionBand.Top else CaptionBand.Bottom

/** The side of the picture the file puts the line on; the middle for one that names none. */
@OptIn(UnstableApi::class)
private fun Cue.side(): Alignment = when {
	position == Cue.DIMEN_UNSET -> Alignment.Center
	positionAnchor == Cue.ANCHOR_TYPE_START && position < 1f / 3 -> AbsoluteAlignment.CenterLeft
	positionAnchor == Cue.ANCHOR_TYPE_END && position > 2f / 3 -> AbsoluteAlignment.CenterRight
	else -> Alignment.Center
}
