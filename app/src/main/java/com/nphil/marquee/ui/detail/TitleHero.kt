package com.nphil.marquee.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.playback.TrailerPlan
import com.nphil.marquee.playback.TrailerPreview
import com.nphil.marquee.ui.components.ArtSpec
import com.nphil.marquee.ui.components.PlexArt
import com.nphil.marquee.ui.components.cardHeight
import com.nphil.marquee.ui.heroSharedElement
import com.nphil.marquee.ui.requests.TmdbArt
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** The hero, and the art in it: where each is on screen frame by frame is what the open-flight test reads. */
const val HeroTag = "detail.hero"
const val HeroArtTag = "detail.hero.art"

/** What the hero draws from the page's first frame on. */
internal class HeroPicture(
	/** The library's key of the poster the page may have been opened from; null for a title from Discover. */
	val ratingKey: String?,
	val art: TitleArt?,
	/** The art of the poster that was tapped, drawn until the hero's own has loaded. */
	val carrier: ArtSpec?,
	val trailer: TrailerPlan?,
	val trailerVisible: Boolean,
)

/**
 * The 16:9 backdrop; the trailer plays over it once it has dwelt long enough, under the same fade into the canvas, so
 * the video blends into the page as the art does. It is on screen from the first frame, before the title has loaded,
 * so it can take the place of the poster that was tapped at once. [beside]: the text stands at its start, so it fades
 * out there too.
 */
@Composable
internal fun Hero(picture: HeroPicture, width: Dp, beside: Boolean, muteTop: Dp, modifier: Modifier = Modifier) {
	val height = cardHeight(width)
	val canvas = lucent.canvas
	Box(
		modifier
			.testTag(HeroTag)
			.then(if (picture.ratingKey != null) Modifier.heroSharedElement(picture.ratingKey, picture.carrier, width, 0.dp) else Modifier)
			.size(width, height)
			.clipToBounds(),
	) {
		TitleArtwork(picture.art, width, height, Modifier.testTag(HeroArtTag), picture.carrier)
		picture.trailer?.let { TrailerPreview(it, picture.trailerVisible, Modifier.matchParentSize(), muteTop) }
		// The art melts into the canvas over its lower half, reaching 85% where the title starts.
		Box(
			Modifier.matchParentSize().background(
				Brush.verticalGradient(
					0.45f to Color.Transparent,
					0.60f to canvas.copy(alpha = 0.10f),
					0.75f to canvas.copy(alpha = 0.35f),
					0.88f to canvas.copy(alpha = 0.70f),
					0.95f to canvas.copy(alpha = 0.85f),
					1f to canvas,
				),
			),
		)
		if (beside) {
			Box(
				Modifier.matchParentSize().background(
					Brush.horizontalGradient(
						0f to canvas,
						0.14f to canvas.copy(alpha = 0.86f),
						0.30f to canvas.copy(alpha = 0.45f),
						0.50f to canvas.copy(alpha = 0.10f),
						0.60f to Color.Transparent,
					),
				),
			)
		}
	}
}

@Composable
private fun TitleArtwork(art: TitleArt?, width: Dp, height: Dp, modifier: Modifier, carrier: ArtSpec? = null) {
	if (art?.tmdb == true) TmdbArt(art.path, width, height, modifier) else PlexArt(art?.path, width, height, modifier, placeholder = carrier)
}

/** Above the hero the art runs on to the top edge as a blurred mirror of its top rows, so the page bleeds under the status bar. */
@Composable
internal fun StatusStrip(picture: HeroPicture, width: Dp) {
	val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
	if (top <= 0.dp || (picture.art == null && picture.carrier == null)) return
	val topPx = with(LocalDensity.current) { top.toPx() }
	Box(Modifier.fillMaxWidth().height(top).clipToBounds()) {
		TitleArtwork(
			picture.art,
			width,
			cardHeight(width),
			Modifier
				.requiredSize(width, cardHeight(width))
				.graphicsLayer {
					transformOrigin = TransformOrigin(0.5f, topPx / 2f / size.height)
					scaleY = -1f
				}
				.blur(20.dp),
			picture.carrier,
		)
		Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(lucent.canvas.copy(alpha = 0.5f), Color.Transparent))))
	}
}

/** The mute button's distance from the top of a hero that starts below the status bar. */
internal val MuteInset = Space.s3
