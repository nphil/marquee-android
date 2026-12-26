package com.nphil.marquee.ui.person

import androidx.compose.ui.geometry.Rect
import com.nphil.marquee.core.PersonPhoto
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The least the shorter side of a tablet's window measures, in dp. */
private const val TABLET = 600f

/** The font scale from which the page counts as large text: shorter previews, wider tiles. */
private const val LARGE_TEXT = 1.5f

/** What the system's bars, the camera and the player's bar take of a window, in dp. */
internal data class PersonInsets(val top: Float = 0f, val left: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/**
 * Where a performer page's parts go in a window of [width] by [height] dp. An upright phone has the portrait above the
 * text; everything else has it in the right corner with the text beside it. The portrait keeps its drawn size on the
 * windows it was drawn for and gives way in smaller ones.
 */
internal data class PersonMetrics(val width: Float, val height: Float, val safe: PersonInsets, val fontScale: Float) {
	val tablet = min(width, height) >= TABLET
	val sideways = width > height
	val large = fontScale >= LARGE_TEXT

	/** An upright phone's page: the portrait is as wide as the window and the text under it. */
	val stacked = !tablet && !sideways

	/** Large type grows by half of what text does. */
	val titleScale = 1f + (fontScale - 1f) / 2f

	private val inset = if (tablet) 24f else 16f
	val left = if (safe.left > 0f) max(inset, safe.left + 8f) else inset
	val right = if (safe.right > 0f) max(inset, safe.right + 8f) else inset

	val portraitWidth = when {
		stacked -> width
		!tablet -> min(330f, width * 0.37f)
		sideways -> min(570f, width * 0.445f)
		else -> min(430f, width * 0.54f)
	}

	/** The portrait at rest; on an upright phone the most it may have, see [stackedPortrait]. */
	val portraitHeight = when {
		stacked -> min(460f, height * 0.56f)
		!tablet -> min(262f, height * 0.64f)
		sideways -> min(510f, height * 0.64f)
		else -> min(620f, height * 0.485f)
	}

	/** The most the portrait grows to beside a biography that is open: an upright tablet keeps the rest for the text under it. */
	val portraitLimit = if (tablet && !sideways) height * 0.7f else height

	val textTop = safe.top + 48f + if (tablet) 16f else 4f
	val textWidth = when {
		stacked -> width - left - right
		!tablet -> width - left - portraitWidth + 40f
		sideways -> width - left - portraitWidth
		else -> width - left - portraitWidth + 20f
	}

	/** The least height of the text beside the portrait, so the titles under it clear the picture. */
	val blockLess = if (tablet && sideways) 20f else 0f
	val pillRise = if (tablet) 92f else 34f
	val previewLines = when {
		!tablet -> if (large && sideways) 2 else 3
		sideways -> if (large) 4 else 9
		else -> if (large) 7 else 14
	}
	private val columns = when {
		stacked -> if (large) 2 else 3
		!tablet -> if (large) 4 else 6
		sideways -> if (large) 5 else 8
		else -> if (large) 3 else 5
	}

	/** A row shows whole tiles and half of the next, so it is plain that it goes on. */
	val tileWidth = floor((width - left - TILE_GAP * columns) / (columns + 0.52f))

	/** The upright phone's portrait takes what the text and one whole row of titles leave of the page. */
	fun stackedPortrait(text: Float, row: Float): Float {
		val least = min(if (large) 260f else 300f, portraitHeight)
		return (height - safe.bottom - ROW_FOOT - row - SHELF_GAP - text + PORTRAIT_OVERLAP).coerceIn(least, portraitHeight)
	}

	companion object {
		const val TILE_GAP = 12f
		const val SHELF_GAP = 20f
		const val PORTRAIT_OVERLAP = 40f
		private const val ROW_FOOT = 8f
	}
}

/** A picture [ratio] wide for its height, as large as [width] by [height] lets it be. */
internal fun fitted(ratio: Float, width: Float, height: Float): Pair<Float, Float> =
	if (ratio * height <= width) ratio * height to height else width to width / ratio

/** The gallery's photos side by side, in the units of its window. */
internal class PhotoStage(
	private val ratios: List<Float>,
	val area: Rect,
	private val window: Rect,
	sideways: Boolean,
	peek: (Float) -> Float,
	private val gap: Float,
	left: Float,
	right: Float,
) {
	private val sizes = ratios.map { fitted(it, area.width - 2 * (peek(it) + gap), area.height) }
	private val starts = FloatArray(ratios.size).also { for (i in 1 until it.size) it[i] = it[i - 1] + sizes[i - 1].first + gap }

	/** The whole row fits, so it does not move from photo to photo. */
	var still = false
		private set

	/** How far the row has moved left when each photo is the current one. */
	private val offsets = FloatArray(ratios.size) { starts[it] + sizes[it].first / 2 - area.width / 2 }.also { at ->
		if (!sideways || at.size < 2) return@also
		val first = -left
		val last = starts.last() + sizes.last().first - area.width + right
		if (last <= first) {
			// The whole row fits: it stands still in the middle and only the light on the photos moves.
			still = true
			at.fill((starts.last() + sizes.last().first - area.width) / 2)
			return@also
		}
		// The row starts at the window's edge and ends there, so no half of a wide screen is empty. Near an edge a photo
		// moves less than its own width at a time, and always some of it.
		at[0] = first
		for (i in 1 until at.size) at[i] = max(at[i], at[i - 1] + least(i - 1))
		at[at.lastIndex] = last
		for (i in at.lastIndex - 1 downTo 0) at[i] = min(at[i], at[i + 1] - least(i))
		if (at[0] < first) for (i in at.indices) at[i] = first + (last - first) * i / at.lastIndex
	}

	private fun least(from: Int) = (starts[from + 1] - starts[from]) * NEAR_EDGE

	/** How far a finger moves to bring in the photo after [index]. */
	fun step(index: Int): Float {
		val i = index.coerceIn(0, max(0, ratios.size - 2))
		if (ratios.size < 2) return area.width
		return max(offsets[i + 1] - offsets[i], least(i))
	}

	/** Photo [index] in the row, with the row at [position] photos. */
	fun place(index: Int, position: Float): Rect {
		val from = floor(position).toInt().coerceIn(0, ratios.lastIndex)
		val to = min(from + 1, ratios.lastIndex)
		val offset = offsets[from] + (offsets[to] - offsets[from]) * (position - from)
		val (width, height) = sizes[index]
		val x = area.left + starts[index] - offset
		val y = area.top + (area.height - height) / 2
		return Rect(x, y, x + width, y + height)
	}

	/** Photo [index] full screen: the whole window for the current one, its neighbours past the edges. */
	fun full(index: Int, position: Float): Rect {
		val (width, height) = fitted(ratios[index], window.width, window.height)
		val x = window.left + (window.width - width) / 2 + (index - position) * (window.width + gap)
		val y = window.top + (window.height - height) / 2
		return Rect(x, y, x + width, y + height)
	}

	private companion object {
		const val NEAR_EDGE = 0.4f
	}
}

/** The first photo of each run taken in one year, and of the photos whose year is not known. */
internal fun yearGroups(photos: List<PersonPhoto>): List<Int> {
	val starts = mutableListOf<Int>()
	var year: String? = null
	photos.forEachIndexed { i, photo ->
		// Core names a run's year once; a photo of another day in it still ends in that year.
		val same = photo.year == null && year.let { it == null || photo.date?.endsWith(it) == true && !photo.date.startsWith("Added") }
		if (i == 0 || !same) {
			starts += i
			year = photo.year
		}
	}
	return starts
}

/** The row of thumbnails under the photos: the current one larger, a gap between years, a year under each group. */
internal class PhotoStrip(
	private val ratios: List<Float>,
	private val groups: List<Int>,
	private val labels: List<Float>,
	private val height: Float,
	/** One dp in the strip's units. */
	private val unit: Float,
	private val view: Float,
	private val left: Float,
	private val right: Float,
) {
	val x = FloatArray(ratios.size)
	val width = FloatArray(ratios.size)
	val tall = FloatArray(ratios.size)
	val labelX = FloatArray(groups.size)

	/** Lays the strip out with [position] photos behind it. */
	fun lay(position: Float) {
		var at = 0f
		var centre = 0f
		var group = -1
		var groupStart = 0f
		for (i in ratios.indices) {
			if (group + 1 < groups.size && groups[group + 1] == i) {
				if (group >= 0) at = max(at - GAP * unit, groupStart + labels[group]) + GROUP_GAP * unit
				group++
				groupStart = at
				labelX[group] = at
			}
			val near = max(0f, 1f - abs(i - position))
			tall[i] = height - SMALLER * unit * (1 - near)
			val rest = (height - SMALLER * unit) * NARROW
			width[i] = rest + (max(height * NARROW, height * ratios[i]) - rest) * near
			at += MARGIN * unit * near
			x[i] = at
			centre += near * (at + width[i] / 2)
			at += width[i] + (MARGIN * near + GAP) * unit
		}
		val total = max(at - GAP * unit, groupStart + (labels.lastOrNull() ?: 0f))
		val shift = if (total <= view - left - right) left else max(min(left, view / 2 - centre), view - right - total)
		for (i in x.indices) x[i] += shift
		for (i in labelX.indices) labelX[i] += shift
	}

	/** The thumbnail under [point], the nearest one when it falls between two. */
	fun at(point: Float): Int = x.indices.minByOrNull { abs(x[it] + width[it] / 2 - point) } ?: 0

	/** What a finger travels from one thumbnail to the next. */
	val step: Float get() = (height - SMALLER * unit) * NARROW + GAP * unit

	private companion object {
		const val GAP = 3f
		const val GROUP_GAP = 14f
		const val SMALLER = 12f
		const val MARGIN = 6f
		const val NARROW = 0.66f
	}
}
