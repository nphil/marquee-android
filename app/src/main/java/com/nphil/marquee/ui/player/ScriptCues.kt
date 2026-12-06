package com.nphil.marquee.ui.player

import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import com.nphil.marquee.data.CueStyling
import com.nphil.marquee.data.SubtitleLook
import kotlin.math.abs
import kotlin.math.roundToInt

/** The cues of one frame, split by whose styling they are drawn with. Picture cues stay with [look] and are never altered. */
internal class DrawnCues(val look: List<Cue>, val file: List<Cue>)

/**
 * Media3 reads an ASS/SSA script into cues that carry the author's colours, size, weight and a position. Under a look
 * that restyles files those are dropped so the viewer's look draws them like any other text; kept, the file's own are
 * drawn as authored. Either way ordinary bottom-centred dialogue loses its pinned position, so it rises with the
 * controls and (restyled) follows the viewer's position and spacing. Signs the script placed stay where it put them.
 */
@OptIn(UnstableApi::class)
internal fun List<Cue>.drawnUnder(look: SubtitleLook, script: Boolean): DrawnCues {
	if (!script || isEmpty()) return DrawnCues(this, emptyList())
	val own = ArrayList<Cue>(size)
	val authored = ArrayList<Cue>()
	for (cue in this) when (look.stylingOf(script = true, picture = cue.bitmap != null)) {
		CueStyling.Picture -> own += cue
		CueStyling.File -> authored += cue.unpinned().dimmed(look.brightness)
		CueStyling.Look -> own += cue.inLook()
	}
	return DrawnCues(own, authored)
}

/** What Media3 puts on a script's bottom-centred dialogue when the line names no position: 95 % down, centred. */
private fun Cue.isPinnedDialogue() = text != null && bitmap == null && verticalType == Cue.TYPE_UNSET && size == Cue.DIMEN_UNSET &&
	lineType == Cue.LINE_TYPE_FRACTION && lineAnchor == Cue.ANCHOR_TYPE_END && abs(line - .95f) < 1e-4f &&
	positionAnchor == Cue.ANCHOR_TYPE_MIDDLE && abs(position - .5f) < 1e-4f

@OptIn(UnstableApi::class)
private fun Cue.unpinned(): Cue =
	if (!isPinnedDialogue()) this
	else buildUpon().setLine(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).setLineAnchor(Cue.TYPE_UNSET)
		.setPosition(Cue.DIMEN_UNSET).setPositionAnchor(Cue.TYPE_UNSET).build()

@OptIn(UnstableApi::class)
private fun Cue.inLook(): Cue {
	val body = text ?: return this
	val plain = SpannableString(body).also { copy ->
		for (span in copy.getSpans(0, copy.length, Any::class.java)) when (span) {
			is ForegroundColorSpan, is BackgroundColorSpan, is AbsoluteSizeSpan, is RelativeSizeSpan, is TypefaceSpan -> copy.removeSpan(span)
			// The look sets the weight; an italic stays, being emphasis the author chose.
			is StyleSpan -> if (span.style == Typeface.BOLD) copy.removeSpan(span) else if (span.style == Typeface.BOLD_ITALIC) {
				val from = copy.getSpanStart(span)
				val to = copy.getSpanEnd(span)
				val flags = copy.getSpanFlags(span)
				copy.removeSpan(span)
				copy.setSpan(StyleSpan(Typeface.ITALIC), from, to, flags)
			}
		}
	}
	return unpinned().buildUpon().setText(plain).setTextSize(Cue.DIMEN_UNSET, Cue.TYPE_UNSET).clearWindowColor().build()
}

/** The viewer's brightness answers glare, not taste: it dims a file's own colours as well. */
@OptIn(UnstableApi::class)
private fun Cue.dimmed(brightness: Int): Cue {
	val body = text
	if (brightness >= 100 || body == null) return this
	val scale = brightness.coerceIn(0, 100) / 100f
	val copy = SpannableString(body)
	for (span in copy.getSpans(0, copy.length, ForegroundColorSpan::class.java)) {
		val from = copy.getSpanStart(span)
		val to = copy.getSpanEnd(span)
		val flags = copy.getSpanFlags(span)
		val colour = span.foregroundColor
		copy.removeSpan(span)
		fun channel(shift: Int) = (((colour shr shift) and 0xFF) * scale).roundToInt()
		copy.setSpan(
			ForegroundColorSpan((colour and 0xFF000000.toInt()) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)),
			from, to, flags,
		)
	}
	return buildUpon().setText(copy).build()
}
