package com.nphil.marquee.ui.player

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import com.nphil.marquee.data.SubtitleBackground
import com.nphil.marquee.data.SubtitleEdge
import com.nphil.marquee.data.SubtitleFont
import com.nphil.marquee.data.SubtitleLook
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The height of a line's letters on a picture 1 high, at size 100. */
internal const val SUBTITLE_TEXT = 0.055f

/** The lengths of a look are pixels of a picture this high. */
internal const val SUBTITLE_PICTURE = 1080f

/**
 * One subtitle in the person's [look] for a picture [pictureHeight] pixels high: the letters, their edge and the box
 * behind them, with the iPhone's measures. The player, the previews and the preset tiles all draw it. The colours,
 * fonts, sizes and boxes a styled file asks for give way to the look, unless it keeps the file's styling; italics and
 * bold always stay, since they carry meaning.
 */
@Composable
internal fun SubtitleLine(text: CharSequence, look: SubtitleLook, pictureHeight: Float, modifier: Modifier = Modifier) {
	val assets = LocalContext.current.assets
	val block = remember(text, look, pictureHeight) {
		SubtitleBlock(text, look, pictureHeight, SubtitleFonts.typeface(assets, look.font, look.isBold))
	}
	Layout(
		modifier = modifier
			.semantics { this.text = AnnotatedString(text.toString()) }
			.drawBehind { block.draw(drawContext.canvas.nativeCanvas) },
	) { _, constraints ->
		block.measure(if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE)
		layout(constraints.constrainWidth(ceil(block.width).toInt()), constraints.constrainHeight(ceil(block.height).toInt())) {}
	}
}

/** Every line of one subtitle, laid out for a width and drawn in passes: the box, the edge in black, the letters. */
private class SubtitleBlock(text: CharSequence, private val look: SubtitleLook, pictureHeight: Float, face: Typeface) {
	private class Row(val letters: StaticLayout, val shade: StaticLayout, val width: Float)

	private val unit = pictureHeight / SUBTITLE_PICTURE
	private val textSize = pictureHeight * SUBTITLE_TEXT * look.size / 100f
	private val edgeWidth = look.edgeWidth * unit
	private val gap = textSize * (look.lineSpacing - 100) / 100f
	private val boxed = look.background != SubtitleBackground.None
	private val padX = if (boxed) look.padding * unit + textSize * 0.2f else 0f
	private val padY = if (boxed) look.padding * unit * 0.5f else 0f
	private val corner = look.cornerRadius * unit
	private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.boxArgb }
	private val fill = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
		typeface = face
		textSize = this@SubtitleBlock.textSize
		color = look.textArgb
	}
	private val edge = TextPaint(fill).apply {
		color = Color.BLACK
		when (look.edge) {
			SubtitleEdge.Outline -> {
				style = Paint.Style.STROKE
				strokeWidth = 2 * edgeWidth
				strokeJoin = Paint.Join.ROUND
			}
			SubtitleEdge.SoftShadow -> {
				val radius = textSize * 0.06f + edgeWidth
				alpha = SOFT_SHADOW
				// The iPhone's radius is two standard deviations; Android's converts to one as 0.577 r + 0.5.
				setShadowLayer(((radius / 2 - 0.5f) / 0.577f).coerceAtLeast(0.1f), 0f, textSize * 0.02f + edgeWidth / 2, Color.BLACK)
			}
			else -> Unit
		}
	}
	private val lines = text.split().map { line ->
		val letters = line.without { it.isStyling() && (!look.keepsFileStyling || !it.isKept()) }
		letters to letters.without { it is ForegroundColorSpan }
	}

	private var available = -1
	private var column = 0
	private var rows: List<Row> = emptyList()

	var width = 0f
		private set
	var height = 0f
		private set

	fun measure(available: Int) {
		if (available == this.available) return
		this.available = available
		val room = (available - 2 * padX).coerceAtLeast(1f)
		column = lines.maxOf { (letters, _) -> ceil(Layout.getDesiredWidth(letters, fill)) + 1 }.coerceAtMost(room).toInt().coerceAtLeast(1)
		rows = lines.map { (letters, shade) ->
			val laid = lay(letters, fill)
			Row(laid, lay(shade, edge), (0 until laid.lineCount).maxOf(laid::getLineWidth))
		}
		width = rows.maxOf { it.width } + 2 * padX
		val pads = if (look.background == SubtitleBackground.LineBox) 2 * padY * rows.size else 2 * padY
		height = (rows.sumOf { it.letters.height } + pads + gap * (rows.size - 1)).coerceAtLeast(0f)
	}

	private fun lay(text: CharSequence, paint: TextPaint) =
		StaticLayout.Builder.obtain(text, 0, text.length, paint, column)
			.setAlignment(Layout.Alignment.ALIGN_CENTER)
			.setIncludePad(false)
			// Another script's letters can be taller than the look's font; they are not drawn over the next line.
			.setUseLineSpacingFromFallbacks(true)
			.setLineSpacing(gap.coerceAtLeast(0f), 1f)
			.build()

	fun draw(canvas: Canvas) {
		var y = 0f
		if (look.background == SubtitleBackground.Window) {
			canvas.drawRoundRect(0f, 0f, width, height, corner, corner, boxPaint)
			y = padY
		}
		val perLine = look.background == SubtitleBackground.LineBox
		if (perLine) {
			var top = 0f
			for (row in rows) {
				val bottom = top + row.letters.height + 2 * padY
				val half = row.width / 2 + padX
				if (row.width > 0f) canvas.drawRoundRect(width / 2 - half, top, width / 2 + half, bottom, corner, corner, boxPaint)
				top = bottom + gap
			}
		}
		// The letters fade together with their edge, so the edge does not show through them.
		val spill = edgeWidth + textSize
		val saved = if (look.opacity < 100) {
			canvas.saveLayerAlpha(-spill, -spill, width + spill, height + spill, (look.opacity * 2.55f).roundToInt())
		} else {
			canvas.save()
		}
		canvas.translate((width - column) / 2, y)
		for (row in rows) {
			if (perLine) canvas.translate(0f, padY)
			drawEdge(canvas, row.shade)
			row.letters.draw(canvas)
			canvas.translate(0f, row.letters.height + gap + if (perLine) padY else 0f)
		}
		canvas.restoreToCount(saved)
	}

	private fun drawEdge(canvas: Canvas, shade: StaticLayout) {
		when (look.edge) {
			SubtitleEdge.None -> Unit
			SubtitleEdge.Outline, SubtitleEdge.SoftShadow -> shade.draw(canvas)
			SubtitleEdge.DropShadow -> stamp(canvas, shade, Color.BLACK, edgeWidth)
			SubtitleEdge.Raised -> {
				stamp(canvas, shade, RELIEF, -edgeWidth / 2)
				stamp(canvas, shade, Color.BLACK, edgeWidth)
			}
			SubtitleEdge.Depressed -> {
				stamp(canvas, shade, RELIEF, edgeWidth / 2)
				stamp(canvas, shade, Color.BLACK, -edgeWidth)
			}
		}
	}

	private fun stamp(canvas: Canvas, shade: StaticLayout, colour: Int, offset: Float) {
		edge.color = colour
		canvas.translate(offset, offset)
		shade.draw(canvas)
		canvas.translate(-offset, -offset)
	}

	private companion object {
		/** 80 per cent. */
		const val SOFT_SHADOW = 204
		const val RELIEF = 0xFFCCCCCC.toInt()

		fun Any.isStyling() = this is ForegroundColorSpan || this is TypefaceSpan ||
			this is BackgroundColorSpan || this is AbsoluteSizeSpan || this is RelativeSizeSpan

		/** Of a styled file's own look, its colours and fonts can stay; the size and the box are always the person's. */
		fun Any.isKept() = this is ForegroundColorSpan || this is TypefaceSpan
	}
}

private fun CharSequence.split(): List<CharSequence> {
	val lines = mutableListOf<CharSequence>()
	var start = 0
	for (i in 0..length) {
		if (i == length || this[i] == '\n') {
			lines += subSequence(start, i)
			start = i + 1
		}
	}
	return lines
}

private inline fun CharSequence.without(drop: (Any) -> Boolean): CharSequence {
	if (this !is Spanned) return this
	val dropped = getSpans(0, length, Any::class.java).filter(drop)
	if (dropped.isEmpty()) return this
	return SpannableString(this).apply { dropped.forEach(::removeSpan) }
}

/** The typefaces of the looks. Main thread only. */
internal object SubtitleFonts {
	private val made = HashMap<Pair<SubtitleFont, Boolean>, Typeface>()

	fun typeface(assets: AssetManager, font: SubtitleFont, bold: Boolean): Typeface = made.getOrPut(font to bold) {
		val weight = if (bold) 700 else 500
		when (font) {
			SubtitleFont.Standard, SubtitleFont.AvenirNext -> Typeface.create(Typeface.SANS_SERIF, weight, false)
			SubtitleFont.Serif -> Typeface.create(Typeface.SERIF, weight, false)
			SubtitleFont.Mono -> Typeface.create(Typeface.MONOSPACE, weight, false)
			SubtitleFont.Legible -> bundled(
				if (bold) 700 else 400,
				listOf("Regular", "Italic", "Bold", "BoldItalic").map { style ->
					Font.Builder(assets, "fonts/AtkinsonHyperlegible-$style.ttf")
						.setWeight(if (style.startsWith("Bold")) 700 else 400)
						.setSlant(if (style.endsWith("Italic")) 1 else 0)
						.build()
				},
			)
			// Italics are slanted by the system, as the family has none here.
			SubtitleFont.Rounded -> bundled(
				weight,
				listOf(500, 700).map { Font.Builder(assets, "fonts/Nunito.ttf").setFontVariationSettings("'wght' $it").setWeight(it).build() },
			)
		}
	}

	/** [fonts] as one family; what they lack comes from the system's fonts. */
	private fun bundled(weight: Int, fonts: List<Font>): Typeface {
		val family = FontFamily.Builder(fonts.first()).apply { fonts.drop(1).forEach(::addFont) }.build()
		return Typeface.create(Typeface.CustomFallbackBuilder(family).setSystemFallback("sans-serif").build(), weight, false)
	}
}
