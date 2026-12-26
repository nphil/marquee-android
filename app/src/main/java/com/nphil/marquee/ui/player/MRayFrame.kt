package com.nphil.marquee.ui.player

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import com.nphil.marquee.core.MRaySize

/** Where the parts of the paused screen stand while M-Ray has it. Every measure is in dp of the window. */
@Immutable
internal class MRayFrame(
	val window: Size,
	/** The window less the system bars and the cutout. */
	val safe: Rect,
	val tablet: Boolean,
	/** Held upright with room under the picture: the picture goes to the top and the people are listed below it. */
	val upright: Boolean,
	/** The film picture, where M-Ray's face boxes are measured. */
	val film: Rect,
	/** The player's picture while M-Ray is not up: in the middle of the window, a letterbox in the file included. */
	val resting: Rect,
	/** How far the picture moves up from the middle of the window; 0 unless [upright]. */
	val lift: Float,
)

/** The height of the title row over an upright picture, before large text. */
private const val TITLE_ROW = 64f

/** An upright picture taller than this part of the window leaves no room for a list under it. */
private const val UPRIGHT_PICTURE = 0.6f

@Composable
internal fun rememberMRayFrame(engine: Player?, frame: MRaySize?, aspect: PlayerAspect, size: IntSize): MRayFrame {
	var video by remember(engine) { mutableStateOf(engine?.videoSize ?: VideoSize.UNKNOWN) }
	DisposableEffect(engine) {
		val listener = object : Player.Listener {
			override fun onVideoSizeChanged(size: VideoSize) {
				video = size
			}
		}
		engine?.addListener(listener)
		onDispose { engine?.removeListener(listener) }
	}
	val density = LocalDensity.current
	val direction = LocalLayoutDirection.current
	val insets = WindowInsets.safeDrawing
	val window = Size(size.width / density.density, size.height / density.density)
	val tablet = !isPhone(window.minDimension.toInt())
	val safe = Rect(
		insets.getLeft(density, direction) / density.density,
		insets.getTop(density) / density.density,
		window.width - insets.getRight(density, direction) / density.density,
		window.height - insets.getBottom(density) / density.density,
	)
	return remember(video, frame, aspect, window, safe, tablet, density.fontScale) {
		mrayFrame(video, frame, aspect, window, safe, tablet, density.fontScale)
	}
}

internal fun mrayFrame(
	video: VideoSize, frame: MRaySize?, aspect: PlayerAspect, window: Size, safe: Rect, tablet: Boolean, fontScale: Float,
): MRayFrame {
	val pixel = video.pixelWidthHeightRatio
	val known = video.width > 0 && video.height > 0
	val shape = if (known) video.width * pixel / video.height else frame?.ratio(1f) ?: (16f / 9f)
	val whole = Rect(0f, 0f, window.width, window.height)
	val fitted = whole.fit(shape)
	val upright = window.height > window.width && fitted.height <= window.height * UPRIGHT_PICTURE
	val resting = when (aspect) {
		PlayerAspect.Fit -> fitted
		PlayerAspect.Fill -> whole.cover(shape)
		else -> whole
	}
	val drawn = if (upright) fitted else resting
	val lift = if (upright) drawn.top - (safe.top + TITLE_ROW * fontScale.coerceAtLeast(1f)) else 0f
	// The server leaves out bars that are part of the file, so its picture can be smaller than the player's.
	val film = drawn.translate(0f, -lift).let { on ->
		val inner = frame?.takeIf { known && aspect != PlayerAspect.Stretch }?.ratio(pixel)
		if (inner == null) on else on.fit(inner)
	}
	return MRayFrame(window, safe, tablet, upright, film, resting, lift)
}

private fun MRaySize.ratio(pixel: Float): Float? = if (width > 0 && height > 0) (width * pixel / height).toFloat() else null

private fun Rect.fit(ratio: Float): Rect = if (width / height < ratio) sized(width, width / ratio) else sized(height * ratio, height)

private fun Rect.cover(ratio: Float): Rect = if (width / height < ratio) sized(height * ratio, height) else sized(width, width / ratio)

private fun Rect.sized(width: Float, height: Float) = Rect(center.x - width / 2, center.y - height / 2, center.x + width / 2, center.y + height / 2)
