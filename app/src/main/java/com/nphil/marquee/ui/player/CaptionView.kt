package com.nphil.marquee.ui.player

import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.nphil.marquee.data.SubtitleEdge
import com.nphil.marquee.data.SubtitleFont
import com.nphil.marquee.data.SubtitleLook

/**
 * How far up the lines move while the controls are over the bottom of the picture, as a share of the screen's height:
 * enough that the lowest line sits above the controls' clearance, on a tall phone and a wide tablet alike.
 */
@OptIn(UnstableApi::class)
@Composable
private fun controlsLift(clearance: Dp): Float {
	val density = LocalDensity.current
	val height = LocalWindowInfo.current.containerSize.height
	if (height <= 0) return 0f
	val clear = with(density) { clearance.toPx() } + WindowInsets.safeDrawing.getBottom(density)
	return (clear / height - SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION).coerceAtLeast(0f)
}

/** The soft shadow: black, see-through, so a line reads on a bright scene without a hard edge. */
private const val SOFT_SHADOW = 0x99000000.toInt()

/**
 * The subtitle lines over the picture, drawn in the person's own [look]: the colours, size and edge come from it, not
 * from the file. With [controlsUp] they stand [clearance] above the bottom, clear of what is there. Nothing is drawn
 * while [cues] is empty, so no caption stays on the panel between lines.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun CaptionView(cues: List<Cue>, look: SubtitleLook, controlsUp: Boolean, modifier: Modifier = Modifier, clearance: Dp = CHROME_BOTTOM_CLEARANCE) {
	val style = remember(look) { look.captionStyle() }
	val lift by animateFloatAsState(
		if (controlsUp) controlsLift(clearance) else 0f,
		MaterialTheme.motionScheme.defaultSpatialSpec(),
		label = "caption lift",
	)
	AndroidView(
		factory = { context -> SubtitleView(context).apply { setApplyEmbeddedFontSizes(false) } },
		update = { view ->
			view.setStyle(style)
			view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * look.size / 100f)
			view.setBottomPaddingFraction(SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION + lift)
			view.setCues(if (look.keepsFileStyling) cues else cues.map { it.inTheLook() })
		},
		modifier = modifier,
	)
}

/** The file's colours, fonts and boxes give way to the look; italics and bold stay, since they carry meaning. */
@OptIn(UnstableApi::class)
private fun Cue.inTheLook(): Cue {
	val plain = buildUpon().clearWindowColor()
	val styled = text as? Spanned ?: return plain.build()
	val copy = SpannableString(styled)
	copy.getSpans(0, copy.length, Any::class.java)
		.filter {
			it is ForegroundColorSpan || it is BackgroundColorSpan || it is TypefaceSpan ||
				it is AbsoluteSizeSpan || it is RelativeSizeSpan
		}
		.forEach(copy::removeSpan)
	return plain.setText(copy).build()
}

@OptIn(UnstableApi::class)
internal fun SubtitleLook.captionStyle(): CaptionStyleCompat {
	val edgeType = when (edge) {
		SubtitleEdge.None -> CaptionStyleCompat.EDGE_TYPE_NONE
		SubtitleEdge.Outline -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
		SubtitleEdge.DropShadow, SubtitleEdge.SoftShadow -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
	}
	val edgeColour = if (edge == SubtitleEdge.SoftShadow) SOFT_SHADOW else Color.BLACK
	return CaptionStyleCompat(textArgb, boxArgb, Color.TRANSPARENT, edgeType, edgeColour, typeface())
}

private fun SubtitleLook.typeface(): Typeface {
	val weight = if (bold) Typeface.BOLD else Typeface.NORMAL
	return when (font) {
		SubtitleFont.Standard -> Typeface.create(Typeface.SANS_SERIF, weight)
		SubtitleFont.Mono -> Typeface.create(Typeface.MONOSPACE, weight)
		SubtitleFont.Legible -> Typeface.create("sans-serif-medium", weight)
	}
}
