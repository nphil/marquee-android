package com.nphil.marquee.ui.person

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.compose.asPainter
import coil3.decode.DataSource
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Precision
import coil3.size.Scale
import com.nphil.marquee.ui.components.LocalPlexImages
import com.nphil.marquee.ui.components.PlexImages
import kotlin.math.max

/** How long a sharper picture takes to come in over the one it replaces. */
private const val SHARPEN_MS = 220

/**
 * A picture that may be replaced by a sharper one in its place: the new one fades in over the old, and nothing is laid
 * out again. What is in memory already is there from the first frame.
 */
@Stable
internal class Picture {
	var painter by mutableStateOf<Painter?>(null)
		private set
	private var before by mutableStateOf<Painter?>(null)
	private val shown = Animatable(1f)

	/** The picture could not be loaded, and there is none to show. */
	var failed by mutableStateOf(false)
		internal set

	/** Width for height, once known. */
	val ratio: Float? get() = painter?.intrinsicSize?.takeIf { it.isSpecified && it.height > 0f }?.let { it.width / it.height }

	/** It covers what is behind it: loaded, and done coming in. */
	val isWhole: Boolean get() = painter != null && shown.value >= 1f

	internal fun put(next: Painter) {
		failed = false
		painter = next
		before = null
	}

	internal suspend fun fadeTo(next: Painter) {
		failed = false
		shown.snapTo(0f)
		before = painter
		painter = next
		shown.animateTo(1f, tween(SHARPEN_MS))
		before = null
	}

	fun draw(scope: DrawScope, rect: Rect, focus: Focus, alpha: Float = 1f) = with(scope) {
		before?.let { cropped(it, rect, focus, alpha) }
		painter?.let { cropped(it, rect, focus, alpha * shown.value) }
	}
}

/** What a crop keeps in view: a part of the picture from 0 to 1, or the face at that point. */
internal data class Focus(val x: Float, val y: Float, val isFace: Boolean = false) {
	/** Where a picture of [size] starts in a frame [room] long, both along one axis. */
	fun start(size: Float, room: Float, part: Float): Float =
		if (isFace) (room / 2 - part * size).coerceIn(room - size, 0f) else (room - size) * part

	companion object {
		/** A portrait keeps a little of what is above the head. */
		val Portrait = Focus(0.5f, 0.12f)

		/** Without a face to go by, a tight crop keeps the top: the middle would cut heads off. */
		val Top = Focus(0.5f, 0f)
	}
}

private fun DrawScope.cropped(painter: Painter, rect: Rect, focus: Focus, alpha: Float) {
	val own = painter.intrinsicSize
	if (!own.isSpecified || own.width <= 0f || own.height <= 0f || alpha <= 0f) return
	val scale = max(rect.width / own.width, rect.height / own.height)
	val size = Size(own.width * scale, own.height * scale)
	translate(rect.left + focus.start(size.width, rect.width, focus.x), rect.top + focus.start(size.height, rect.height, focus.y)) {
		with(painter) { draw(size, alpha) }
	}
}

/**
 * The picture at [address], decoded for a frame of [width] by [height] pixels. Another address, or a larger frame,
 * loads behind the picture on show and fades in over it.
 */
@Composable
internal fun rememberPicture(address: String?, width: Int, height: Int, scale: Scale = Scale.FILL): Picture {
	val context = LocalContext.current
	val images = LocalPlexImages.current
	val loader = SingletonImageLoader.get(context)
	val request = remember(address, width, height, images, scale) { address?.let { pictureRequest(context, images, it, width, height, scale) } }
	val picture = remember { Picture() }
	var first by remember { mutableStateOf(true) }
	remember(request) {
		if (picture.painter == null && request != null) {
			request.memoryCacheKey?.let { loader.memoryCache?.get(MemoryCache.Key(it)) }?.let { picture.put(it.image.asPainter(context)) }
		}
	}
	LaunchedEffect(request) {
		if (request == null) return@LaunchedEffect
		val result = loader.execute(request)
		if (result is SuccessResult) {
			val next = result.image.asPainter(context)
			// The very picture on show, asked for again: nothing to fade.
			if (result.dataSource == DataSource.MEMORY_CACHE && first) picture.put(next) else picture.fadeTo(next)
			first = false
		} else if (picture.painter == null) {
			picture.failed = true
		}
	}
	return picture
}

/** Whether Core gave the address of a public picture, which is asked for as it stands; the rest is the server's. */
private fun isPublic(address: String): Boolean =
	address.startsWith("https://image.tmdb.org/") || Regex("^https://[a-z]+\\.wikimedia\\.org/").containsMatchIn(address)

private fun pictureRequest(context: Context, images: PlexImages?, address: String, width: Int, height: Int, scale: Scale): ImageRequest? {
	val size = coil3.size.Size(width.coerceAtLeast(1), height.coerceAtLeast(1))
	if (!isPublic(address)) return images?.request(context, address, width, height)?.newBuilder()?.scale(scale)?.build()
	return ImageRequest.Builder(context)
		.data(address)
		.size(size)
		.scale(scale)
		.precision(Precision.INEXACT)
		.memoryCacheKey("$address|${width}x$height|$scale")
		.build()
}

/** How a portrait at rest fades into the page: under the text of an upright phone, or on the side of the text and below. */
internal enum class PortraitFade { Under, Beside }

private val UnderStops = arrayOf(0f to 1f, 0.5f to 1f, 0.62f to 0.88f, 0.75f to 0.55f, 0.87f to 0.18f, 0.98f to 0f, 1f to 0f)
private val SideStops = arrayOf(0f to 0f, 0.10f to 0.13f, 0.24f to 0.53f, 0.36f to 0.87f, 0.48f to 1f, 1f to 1f)
private val FootStops = arrayOf(0f to 1f, 0.62f to 1f, 0.80f to 0.6f, 0.92f to 0.2f, 1f to 0f)

private fun stops(from: Array<Pair<Float, Float>>, strength: Float) =
	Array(from.size) { i -> from[i].first to Color.Black.copy(alpha = 1f - (1f - from[i].second) * strength) }

private val layer = Paint()

/**
 * [draw] inside [rect] with corners of [radius], fading into what is behind it as [fade] says. [strength] runs from 1,
 * the portrait as it stands in the page, to 0, the whole picture: the portrait and the photo it grows into are drawn by
 * these same lines, so there is no moment at which one takes over from the other.
 */
internal fun DrawScope.portrait(rect: Rect, radius: Float, fade: PortraitFade?, strength: Float, path: Path, draw: DrawScope.() -> Unit) {
	if (rect.width <= 0f || rect.height <= 0f) return
	val whole: DrawScope.() -> Unit = {
		path.rewind()
		path.addRoundRect(RoundRect(rect, CornerRadius(radius)))
		clipPath(path) { draw() }
	}
	if (fade == null || strength <= 0f) {
		whole()
		return
	}
	drawIntoCanvas { canvas ->
		canvas.saveLayer(rect, layer)
		whole()
		val (at, size) = rect.topLeft to rect.size
		fun mask(brush: Brush) = drawRect(brush, at, size, blendMode = BlendMode.DstIn)
		when (fade) {
			PortraitFade.Under -> {
				val shade = Brush.verticalGradient(
					0f to Color.Black.copy(alpha = 0.5f * strength), 1f to Color.Transparent, startY = rect.top, endY = rect.top + TOP_SHADE * density,
				)
				drawRect(shade, at, Size(rect.width, TOP_SHADE * density))
				mask(Brush.verticalGradient(*stops(UnderStops, strength), startY = rect.top, endY = rect.bottom))
			}
			PortraitFade.Beside -> {
				mask(Brush.horizontalGradient(*stops(SideStops, strength), startX = rect.left, endX = rect.right))
				mask(Brush.verticalGradient(*stops(FootStops, strength), startY = rect.top, endY = rect.bottom))
				mask(
					Brush.verticalGradient(
						*stops(arrayOf(0f to 0.33f, 0.42f to 0.4f, 1f to 1f), strength), startY = rect.top, endY = rect.top + HEAD_FADE * density,
					),
				)
			}
		}
		canvas.restore()
	}
}

/** The dark at the top of an upright phone's portrait, behind the clock and the back arrow, in dp. */
private const val TOP_SHADE = 100f

/** Where the corner portrait is whole again under the clock, in dp. */
private const val HEAD_FADE = 52f

/** [picture] filling its place, with nothing but its own pixels; used for the small round portrait. */
@Composable
internal fun PictureBox(picture: Picture, focus: Focus, modifier: Modifier) {
	Canvas(modifier) { picture.draw(this, Rect(Offset.Zero, size), focus) }
}
