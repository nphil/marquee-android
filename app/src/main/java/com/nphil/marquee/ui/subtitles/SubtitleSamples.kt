package com.nphil.marquee.ui.subtitles

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * Text that tests a look: scripts with accents, ideographs and right-to-left writing, symbols, italics, and a styled
 * file's own colour.
 */
internal enum class SubtitleSample(val title: String, val text: CharSequence) {
	Accents("Accents", "Crème brûlée for the señor?\nNo, déjà vu: the naïve façade."),
	Cjk("CJK", "明日は雨が降るでしょう。\n내일은 비가 올 거예요."),
	Rtl("Arabic, Hebrew", "مرحبًا، كيف حالك؟\nשלום, מה שלומך?"),
	Symbols("Symbols, Emoji", "♪ Rain on the window ♪\n[door creaks] 😮 3½ hours → 4"),
	Italics(
		"Italics",
		SpannableStringBuilder()
			.append("Previously…", StyleSpan(Typeface.ITALIC), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			.append("\nShe said ")
			.append("never", StyleSpan(Typeface.BOLD), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			.append(" again."),
	),
	Styled(
		"Styled File",
		SpannableStringBuilder()
			.append("Mission control:", StyleSpan(Typeface.ITALIC), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			.append("\nWe have liftoff.")
			.apply { setSpan(ForegroundColorSpan(Color(0.55f, 0.85f, 1f).toArgb()), 0, indexOf("\n"), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) },
	),
	;

	val next: SubtitleSample get() = entries[(ordinal + 1) % entries.size]
}

/** Pictures to judge a look against: a bright day, a dark night and white snow. */
internal enum class SubtitleScene(val title: String, top: Color, middle: Color, bottom: Color) {
	Daylight("Daylight", Color(0.45f, 0.68f, 0.92f), Color(0.86f, 0.9f, 0.9f), Color(0.78f, 0.7f, 0.5f)),
	Night("Night", Color(0.02f, 0.03f, 0.08f), Color(0.07f, 0.09f, 0.2f), Color(0.16f, 0.12f, 0.1f)),
	Snow("Snow", Color(0.86f, 0.9f, 0.95f), Color(0.98f, 0.98f, 0.98f), Color(0.9f, 0.92f, 0.95f)),
	;

	val picture: Brush = Brush.verticalGradient(listOf(top, middle, bottom))

	companion object {
		/** Behind a preset's sample: neither bright nor dark, so light text, dark edges and boxes all show. */
		val presets: Brush = Brush.verticalGradient(
			listOf(Color(0.24f, 0.36f, 0.48f), Color(0.42f, 0.36f, 0.38f), Color(0.2f, 0.17f, 0.2f)),
		)
	}
}
