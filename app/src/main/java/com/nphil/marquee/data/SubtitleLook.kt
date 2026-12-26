package com.nphil.marquee.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class SubtitleFont(val title: String) {
	@SerialName("standard") Standard("System"),
	@SerialName("serif") Serif("Serif"),
	@SerialName("mono") Mono("Monospaced"),
	@SerialName("legible") Legible("Atkinson Hyperlegible"),
	@SerialName("rounded") Rounded("Rounded"),

	/** Comes with iPhones only; a preset from one keeps it, and the system font is drawn here. */
	@SerialName("avenirNext") AvenirNext("Avenir Next"),
}

/** Text colours; the channels are the iPhone's, 0 to 1. */
@Serializable
enum class SubtitleColour(val title: String, val red: Float, val green: Float, val blue: Float) {
	@SerialName("white") White("White", 1f, 1f, 1f),
	@SerialName("softWhite") SoftWhite("Soft White", .88f, .88f, .88f),
	@SerialName("yellow") Yellow("Yellow", 1f, .9f, .3f),
	@SerialName("cyan") Cyan("Cyan", .45f, 1f, 1f),
	@SerialName("green") Green("Green", .5f, .95f, .5f),
	@SerialName("pink") Pink("Pink", 1f, .62f, .84f),
}

@Serializable
enum class SubtitleEdge(val title: String) {
	@SerialName("none") None("None"),
	@SerialName("outline") Outline("Outline"),
	@SerialName("dropShadow") DropShadow("Drop Shadow"),
	@SerialName("raised") Raised("Raised"),
	@SerialName("depressed") Depressed("Depressed"),
	@SerialName("softShadow") SoftShadow("Soft Shadow"),
}

@Serializable
enum class SubtitleBackground(val title: String) {
	@SerialName("none") None("None"),
	@SerialName("lineBox") LineBox("Line Box"),
	@SerialName("window") Window("Window"),
}

@Serializable
enum class SubtitleBoxColour(val title: String, val red: Float, val green: Float, val blue: Float) {
	@SerialName("black") Black("Black", 0f, 0f, 0f),
	@SerialName("plum") Plum("Plum", .24f, .1f, .24f),
	@SerialName("slate") Slate("Slate", .15f, .19f, .25f),
	@SerialName("brown") Brown("Brown", .24f, .15f, .09f),
}

@Serializable
enum class SubtitleAnchor(val title: String) {
	@SerialName("bottom") Bottom("Bottom"),
	@SerialName("top") Top("Top"),
}

@Serializable
enum class SubtitleReveal(val title: String) {
	@SerialName("off") Off("Off"),
	@SerialName("word") Word("Word by Word"),
	@SerialName("line") Line("Line by Line"),
}

/**
 * How text subtitles look over the picture: Core's `SubtitleLook`, whose rules, presets and stored form both platforms
 * share. The lists are the values its settings can have. Sizes and opacities are percentages; the other lengths are
 * pixels of a 1080-line picture and scale with the picture's height.
 */
@Immutable
@Serializable
data class SubtitleLook(
	/** The built-in preset the look started from. */
	val preset: String = "blend",
	val font: SubtitleFont = SubtitleFont.Standard,
	val isBold: Boolean = true,
	val size: Int = 100,
	val colour: SubtitleColour = SubtitleColour.White,
	val opacity: Int = 90,
	val edge: SubtitleEdge = SubtitleEdge.SoftShadow,
	val edgeWidth: Int = 2,
	val background: SubtitleBackground = SubtitleBackground.None,
	val backgroundColour: SubtitleBoxColour = SubtitleBoxColour.Black,
	val backgroundOpacity: Int = 75,
	val cornerRadius: Int = 0,
	val padding: Int = 6,
	val anchor: SubtitleAnchor = SubtitleAnchor.Bottom,
	val edgeDistance: Int = 100,
	val lineSpacing: Int = 100,
	/** The colour is lifted off pure white a little, so a line never reads as the brightest thing in a dark scene. */
	val blendsWithVideo: Boolean = true,
	val reveal: SubtitleReveal = SubtitleReveal.Off,
	/** A styled file's own colours and fonts are drawn; off draws it in this look too, keeping italics and bold. */
	@SerialName("fileStyling") val keepsFileStyling: Boolean = false,
	/** The profile's preset the look came from. */
	val savedPreset: String? = null,
) {
	/** The text colour as drawn, solid: [opacity] fades the letters and their edge together. */
	val textArgb: Int
		get() {
			fun channel(value: Float) = if (blendsWithVideo) value * SOFTEN_SCALE + SOFTEN_LIFT else value
			return argb(100, channel(colour.red), channel(colour.green), channel(colour.blue))
		}

	/** The box's colour as drawn. */
	val boxArgb: Int get() = argb(backgroundOpacity, backgroundColour.red, backgroundColour.green, backgroundColour.blue)

	companion object {
		val SIZES = listOf(75, 85, 100, 115, 130, 150, 175, 200)
		val OPACITIES = listOf(25, 50, 75, 90, 100)
		val EDGE_WIDTHS = listOf(1, 2, 3, 4, 5, 6)
		val CORNER_RADII = listOf(0, 4, 8, 12, 16, 24)
		val PADDINGS = listOf(0, 4, 6, 10, 16, 24)
		val EDGE_DISTANCES = listOf(40, 60, 80, 100, 130, 160, 200)
		val LINE_SPACINGS = listOf(80, 90, 100, 115, 130, 150)

		// Soften maps 1.0 to 0.94, so the brightest subtitle sits a little under the panel's white.
		private const val SOFTEN_SCALE = 0.88f
		private const val SOFTEN_LIFT = 0.06f

		private fun argb(percent: Int, red: Float, green: Float, blue: Float): Int {
			fun byte(value: Float) = (value * 255f).roundToInt().coerceIn(0, 255)
			return (byte(percent / 100f) shl 24) or (byte(red) shl 16) or (byte(green) shl 8) or byte(blue)
		}
	}
}
