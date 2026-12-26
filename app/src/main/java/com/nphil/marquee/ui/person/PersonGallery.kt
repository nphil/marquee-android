package com.nphil.marquee.ui.person

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp as lerpRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.PersonPage
import com.nphil.marquee.core.PersonPhoto
import com.nphil.marquee.ui.player.PlayerInk
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 4f
private const val TAP_ZOOM = 2.5f

/** How long a full screen photo's words stay after the last tap. */
private const val WORDS_DWELL_MS = 3000L
private const val WORDS_FADE_MS = 120

/** The smallest a photo gets under a finger that is pulling it away. */
private const val PULLED_SCALE = 0.8f

/** A pull or flick, in dp and dp a second, after which letting go puts the photo back in the page. */
private const val PULL = 96f
private const val FLICK = 900f

/** A number that glides to where it is sent, from wherever it is and at the speed it has. */
@Stable
internal class Glide(start: Float, private val scope: CoroutineScope) {
	var value by mutableFloatStateOf(start)
		private set
	private var speed = 0f
	private var job: Job? = null

	fun set(to: Float) {
		job?.cancel()
		speed = 0f
		value = to
	}

	fun to(target: Float, spec: AnimationSpec<Float>, velocity: Float = speed, then: () -> Unit = {}) {
		job?.cancel()
		job = scope.launch {
			animate(value, target, velocity, spec) { at, going ->
				value = at
				speed = going
			}
			speed = 0f
			then()
		}
	}
}

/**
 * The photos over a performer's page. [grow] runs from the portrait in the page (0) to the photo in the gallery (1),
 * [full] from there to the whole screen and [at] along the photos; a finger moves the same numbers that the springs do,
 * so anything can be caught or turned round on its way.
 */
@Stable
internal class PersonGalleryState(scope: CoroutineScope, private val onOpen: (Boolean) -> Unit) {
	var photos by mutableStateOf(emptyList<PersonPhoto>())
		private set

	/** The gallery is on screen, if only as a photo on its way back. */
	var visible by mutableStateOf(false)
		private set

	/** The gallery is open or opening, and takes the touches. */
	var open by mutableStateOf(false)
		private set
	var isFull by mutableStateOf(false)
		private set
	var wordsShown by mutableStateOf(true)

	/** The portrait's own shape, for a photo whose size the service does not say. */
	var portraitRatio by mutableStateOf<Float?>(null)
		private set
	val grow = Glide(0f, scope)
	val full = Glide(0f, scope)
	val at = Glide(0f, scope)
	val pullX = Glide(0f, scope)
	val pullY = Glide(0f, scope)
	val zoom = Glide(1f, scope)
	val panX = Glide(0f, scope)
	val panY = Glide(0f, scope)
	var tablet = false

	val current: Int get() = at.value.roundToInt().coerceIn(0, max(0, photos.lastIndex))

	/** A person's only photo has no gallery: it opens straight to the whole screen. */
	val solo: Boolean get() = photos.size == 1

	/** The page's portrait is out of its place, being the photo that grows or shrinks. */
	val holdsPortrait: Boolean by derivedStateOf { visible && at.value < 0.5f }

	/** Critically damped, so nothing overshoots: about 260 ms on a phone and 350 ms across a tablet. */
	private val move: AnimationSpec<Float>
		get() = spring(Spring.DampingRatioNoBouncy, if (tablet) 356f else 650f, visibilityThreshold = 0.001f)
	private val moveBy: AnimationSpec<Float>
		get() = spring(Spring.DampingRatioNoBouncy, if (tablet) 356f else 650f, visibilityThreshold = 0.5f)

	fun show(page: PersonPage, portrait: Picture) {
		if (!visible) {
			val given = page.photos.ifEmpty { page.portrait?.let { listOf(PersonPhoto("portrait", it, it)) } ?: return }
			photos = given
			portraitRatio = portrait.ratio
			at.set(0f)
			release(now = true)
			full.set(if (given.size == 1) 1f else 0f)
			isFull = given.size == 1
			visible = true
		}
		wordsShown = true
		open = true
		onOpen(true)
		grow.to(1f, move)
	}

	/** One step back: from the whole screen to the gallery, from there to the page. */
	fun back() {
		if (isFull && !solo) {
			isFull = false
			full.to(0f, move)
			release()
		} else {
			close()
		}
	}

	private fun close() {
		open = false
		zoom.to(1f, move)
		panX.to(0f, moveBy)
		panY.to(0f, moveBy)
		grow.to(0f, move) {
			visible = false
			isFull = false
			onOpen(false)
		}
	}

	fun goFull() {
		isFull = true
		wordsShown = true
		full.to(1f, move)
	}

	fun go(index: Int, velocity: Float = 0f) = at.to(index.coerceIn(0, photos.lastIndex).toFloat(), move, velocity)

	/** Lets go of the photo: it goes back to its place and its own size. */
	fun release(now: Boolean = false) {
		if (now) {
			listOf(pullX, pullY, panX, panY).forEach { it.set(0f) }
			zoom.set(1f)
		} else {
			listOf(pullX, pullY, panX, panY).forEach { it.to(0f, moveBy) }
			zoom.to(1f, move)
		}
	}

	fun zoomTo(scale: Float, x: Float, y: Float) {
		zoom.to(scale, move)
		panX.to(x, moveBy)
		panY.to(y, moveBy)
	}
}

/** The gallery's measures in pixels for one window and one person's photos. */
private class GalleryFrame(
	val stage: PhotoStage,
	val strip: PhotoStrip?,
	val stripArea: Rect,
	val years: List<Pair<Int, TextLayoutResult>>,
	val caption: Rect,
	val window: Rect,
)

/**
 * The gallery itself, over the page and in its bounds. Every photo keeps one place in the drawing from the portrait to
 * the whole screen, and only numbers change between them: nothing is laid out while something moves.
 */
@Composable
internal fun PersonGallery(state: PersonGalleryState, name: String, portrait: Picture, portraitRect: () -> Rect, m: PersonMetrics, awake: Boolean) {
	if (!state.visible) return
	val density = LocalDensity.current
	val measurer = rememberTextMeasurer()
	val photos = state.photos
	val words = captionStyles()
	val yearStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
	val compact = !m.tablet && m.sideways
	val frame = remember(photos, state.portraitRatio, m, density, words) {
		with(density) { galleryFrame(photos, state.portraitRatio ?: PORTRAIT_RATIO, m, measurer, words, yearStyle) }
	}
	val current by remember(state) { derivedStateOf { state.current } }
	val photo = photos[current]
	val canvas = lucent.canvas
	val fill = lucent.trackOff

	PredictiveBackHandler(enabled = state.open && awake) { progress ->
		val far = frame.window.height * 0.12f
		try {
			progress.collect { if (state.zoom.value == 1f) state.pullY.set(it.progress * far) }
			state.back()
		} catch (e: CancellationException) {
			state.release()
			throw e
		}
	}
	val patience = LocalAccessibilityManager.current
	LaunchedEffect(state.isFull, state.wordsShown, current) {
		if (state.isFull && state.wordsShown) {
			delay(patience?.calculateRecommendedTimeoutMillis(WORDS_DWELL_MS, containsText = true, containsControls = true) ?: WORDS_DWELL_MS)
			state.wordsShown = false
		}
	}

	/** How much of the gallery around the photo is there: it comes once the photo is half way. */
	val around = remember(state, frame) { { smooth((state.grow.value - 0.55f) / 0.45f) * (1 - pulled(state, frame)) * (1 - state.full.value) } }

	val pictures = stagePictures(state, frame, portrait, m)
	val path = remember { Path() }
	val touch = rememberUpdatedState(frame)
	Box(
		Modifier
			.fillMaxSize()
			.semantics { paneTitle = "Photos of $name" }
			.then(if (state.open) Modifier.pointerInput(state) { galleryGestures(state) { touch.value } } else Modifier),
	) {
		Canvas(Modifier.fillMaxSize()) {
			val grow = state.grow.value
			val full = state.full.value
			val away = pulled(state, frame)
			val shade = (grow * 1.3f).coerceIn(0f, 1f) * (1 - 0.8f * away)
			drawRect(canvas, alpha = shade)
			if (full > 0f) drawRect(Color.Black, alpha = shade * full)
			val now = state.current
			val at = state.at.value
			val home = lerp(frame.stage.place(now, at), frame.stage.full(now, at), full)
			val rect = held(home, state, frame, away)
			val flying = if (state.holdsPortrait) lerp(portraitRect(), rect, grow) else rect
			// A row that stands still shows by its light which photo it is on.
			val light = { index: Int -> if (frame.stage.still) 1 - (1 - UNLIT) * abs(index - at).coerceAtMost(1f) * (1 - full) else 1f }
			for ((index, pair) in pictures) if (index != now) {
				// The others come and go at the side of the one that flies, never under it.
				val beside = if (index > now) flying.right - rect.right else flying.left - rect.left
				val rect = lerp(frame.stage.place(index, at), frame.stage.full(index, at), full).translate(if (grow < 1f) beside else 0f, 0f)
				if (rect.right <= 0f || rect.left >= size.width) continue
				val alpha = if (full >= 1f) grow else around() * light(index)
				if (alpha <= 0f) continue
				val radius = Radius.card.toPx() * (1 - full)
				portrait(rect, radius, null, 0f, path) { pair.draw(this, rect, Focus.Top, fill, alpha) }
			}
			val pair = pictures.firstOrNull { it.first == now }?.second ?: return@Canvas
			if (state.holdsPortrait) {
				// The portrait on its way: from its place in the page, where it is drawn just like this, to this photo's.
				val radius = Radius.card.toPx() * (1 - full) * grow
				portrait(flying, radius, if (m.stacked) PortraitFade.Under else PortraitFade.Beside, 1 - grow, path) {
					pair.draw(this, flying, Focus.Portrait, fill, 1 - (1 - light(now)) * grow)
				}
			} else {
				// Another photo has no place in the page: it goes where it is while the portrait comes back there.
				portrait(rect, Radius.card.toPx() * (1 - full), null, 0f, path) { pair.draw(this, rect, Focus.Top, fill, grow * light(now)) }
			}
		}

		val place = "Photo ${current + 1} of ${photos.size}"
		val spoken = listOfNotNull(if (state.solo) "Photo of $name" else place, photo.event, photo.date, photo.credit).joinToString(", ")
		// What a screen reader finds where the photos are drawn.
		Box(
			Modifier
				.fillMaxWidth()
				.height(with(density) { frame.stage.area.bottom.toDp() })
				.testTag(if (state.isFull) "person_full" else "person_gallery")
				.clearAndSetSemantics {
					contentDescription = spoken
					liveRegion = LiveRegionMode.Polite
					if (!state.isFull) onClick("Full screen") { state.goFull(); true }
					customActions = buildList {
						if (current < photos.lastIndex) add(CustomAccessibilityAction("Next photo") { state.go(current + 1); true })
						if (current > 0) add(CustomAccessibilityAction("Previous photo") { state.go(current - 1); true })
					}
				},
		)

		if (!state.solo) {
			if (!compact) Text(
				"${current + 1} of ${photos.size}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
				color = lucent.ink2, textAlign = TextAlign.Center,
				modifier = Modifier.fillMaxWidth().padding(top = (m.safe.top + 14f).dp).graphicsLayer { alpha = around() }.clearAndSetSemantics {},
			)
			Caption(photo, words, lucent.ink, lucent.ink2, lucent.accentText, if (compact) "${current + 1} of ${photos.size}" else null, frame.caption, state.open && !state.isFull) {
				around() * betweenPhotos(state)
			}
			if (frame.strip != null) Strip(state, frame, m, around)
		}
		FullWords(state, frame, photo, words, m)
		CloseButton(state, m, around)
	}
}

private const val PORTRAIT_RATIO = 2f / 3f

/** The light on the photos beside the current one, where the whole row fits and nothing moves to show which it is. */
private const val UNLIT = 0.45f

private fun smooth(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

private fun lerp(a: Rect, b: Rect, t: Float): Rect = if (t <= 0f) a else if (t >= 1f) b else lerpRect(a, b, t)

/** The caption fades out and in as one photo passes to the next, following the finger. */
private fun betweenPhotos(state: PersonGalleryState): Float = (1 - 2.4f * abs(state.at.value - state.current)).coerceIn(0f, 1f)

/** How far a photo has been pulled away, from 0 to 1. */
private fun pulled(state: PersonGalleryState, frame: GalleryFrame): Float = (abs(state.pullY.value) / (frame.window.height * 0.5f)).coerceIn(0f, 1f)

/** The current photo under the fingers: pulled away and a little smaller for it, or zoomed about the middle of the screen. */
private fun held(home: Rect, state: PersonGalleryState, frame: GalleryFrame, away: Float): Rect {
	val scale = (1 - (1 - PULLED_SCALE) * away) * state.zoom.value
	if (scale == 1f && state.pullX.value == 0f && state.pullY.value == 0f && state.panX.value == 0f && state.panY.value == 0f) return home
	val about = if (state.isFull) frame.window.center else home.center
	val centre = about + (home.center - about) * scale + Offset(state.pullX.value + state.panX.value, state.pullY.value + state.panY.value)
	return Rect(centre - Offset(home.width, home.height) * (scale / 2), Size(home.width * scale, home.height * scale))
}

/** A photo's small picture with its sharp one over it. */
private class PhotoPictures(val small: Picture, val sharp: Picture) {
	fun draw(scope: DrawScope, rect: Rect, focus: Focus, fill: Color, alpha: Float) {
		if (small.painter == null && sharp.painter == null) scope.drawRect(fill, rect.topLeft, rect.size, alpha = alpha)
		// Never both once the sharp one is in: two see-through layers would let through less than asked for.
		if (!sharp.isWhole) small.draw(scope, rect, focus, alpha)
		sharp.draw(scope, rect, focus, alpha)
	}
}

/** The photos near the current one, loaded as large as they are shown. The rest hold no picture, however many there are. */
@Composable
private fun stagePictures(state: PersonGalleryState, frame: GalleryFrame, portrait: Picture, m: PersonMetrics): List<Pair<Int, PhotoPictures>> {
	val density = LocalDensity.current
	val middle by remember(state) { derivedStateOf { state.current } }
	val zoomed by remember(state) { derivedStateOf { state.zoom.value > 1.2f } }
	val reach = if (m.sideways) 3 else 1
	val near = (middle - reach).coerceAtLeast(0)..(middle + reach).coerceAtMost(state.photos.lastIndex)
	return near.map { index ->
		val photo = state.photos[index]
		key(photo.id) {
			val rect = frame.stage.place(index, index.toFloat())
			val whole = frame.stage.full(index, index.toFloat())
			val size = when {
				index == middle && state.isFull && zoomed -> whole.width.roundToInt() * 2 to whole.height.roundToInt() * 2
				index == middle && state.isFull -> whole.width.roundToInt() to whole.height.roundToInt()
				else -> rect.width.roundToInt() to rect.height.roundToInt()
			}
			// The portrait is already on screen and is what the first photo starts as.
			val small = if (index == 0) portrait else with(density) { rememberPicture(photo.thumb, THUMB.dp.roundToPx(), THUMB.dp.roundToPx()) }
			val sharp = rememberPicture(photo.large, size.first, size.second)
			index to remember(small, sharp) { PhotoPictures(small, sharp) }
		}
	}
}

/** The thumbnails are decoded once for the strip and the photo that waits for its large picture, in dp. */
private const val THUMB = 96f

private data class CaptionStyles(val event: TextStyle, val line: TextStyle)

@Composable
private fun captionStyles(): CaptionStyles {
	val type = MaterialTheme.typography
	return remember(type) { CaptionStyles(type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, lineHeight = type.bodyLarge.fontSize * 1.35f), type.bodyMedium.copy(lineHeight = type.bodyMedium.fontSize * 1.4f)) }
}

private fun date(photo: PersonPhoto, count: String?): String? = listOfNotNull(photo.date, count).joinToString(" · ").ifEmpty { null }

private fun Density.galleryFrame(
	photos: List<PersonPhoto>, portraitRatio: Float, m: PersonMetrics, measurer: TextMeasurer, words: CaptionStyles, yearStyle: TextStyle,
): GalleryFrame {
	val compact = !m.tablet && m.sideways
	val wide = m.sideways
	val ratios = photos.map { photo -> if (photo.width != null && photo.height != null && photo.height > 0) (photo.width / photo.height).toFloat() else portraitRatio }
	val captionWidth = when {
		!wide -> m.width - m.left - m.right
		m.tablet -> if (m.large) 560f else 400f
		else -> if (m.large) m.width - m.left - m.right else 380f
	}.dp.toPx()
	// The room for words is this person's longest, so the photos and thumbnails stand still as the words change. Only the
	// longest few are measured: sixty captions would cost the opening its first frames.
	val room = Constraints(maxWidth = captionWidth.toInt())
	fun tall(photo: PersonPhoto): Int = listOfNotNull(
		photo.event?.let { measurer.measure(it, words.event, constraints = room) },
		date(photo, if (compact) "${photos.size} of ${photos.size}" else null)?.let { measurer.measure(it, words.line, constraints = room) },
		photo.credit?.let { measurer.measure(it, words.line, constraints = room) },
	).sumOf { it.size.height }
	val captionHeight = photos.sortedByDescending { listOfNotNull(it.event, it.date, it.credit).sumOf { line -> 24 + line.length } }.take(6).maxOf(::tall)

	val showsStrip = photos.size > 2 && !(compact && m.large)
	val thumb = (if (m.tablet) 72 else if (compact) 44 else 60).dp.toPx()
	val groups = yearGroups(photos)
	val years = if (!showsStrip) emptyList() else groups.mapIndexedNotNull { i, start -> photos[start].year?.let { i to measurer.measure(it, yearStyle) } }
	val yearHeight = years.maxOfOrNull { it.second.size.height } ?: 0
	val stripHeight = if (!showsStrip) 0f else thumb + if (yearHeight > 0) 4.dp.toPx() + yearHeight else 0f

	val window = Rect(0f, 0f, m.width.dp.toPx(), m.height.dp.toPx())
	val low = m.safe.bottom.dp.toPx() + (if (compact) 8 else if (m.tablet && !m.sideways) 16 else 8).dp.toPx()
	val above = (if (compact) 8 else 16).dp.toPx()
	val footHeight = above + low + if (wide) max(captionHeight.toFloat(), stripHeight) else captionHeight + if (showsStrip) 14.dp.toPx() + stripHeight else 0f
	val foot = window.bottom - footHeight + above
	val top = (m.safe.top + if (compact) 0f else 56f).dp.toPx()
	val left = m.left.dp.toPx()
	val right = m.right.dp.toPx()
	val inner = footHeight - above - low
	val caption = if (wide) Rect(Offset(left, foot + (inner - captionHeight) / 2), Size(captionWidth, captionHeight.toFloat())) else Rect(Offset(left, foot), Size(captionWidth, captionHeight.toFloat()))
	val stripArea = if (wide) Rect(caption.right + 24.dp.toPx(), foot + (inner - stripHeight) / 2, window.right, foot + (inner + stripHeight) / 2)
	else Rect(0f, foot + captionHeight + 14.dp.toPx(), window.right, foot + captionHeight + 14.dp.toPx() + stripHeight)
	return GalleryFrame(
		stage = PhotoStage(
			ratios, Rect(0f, top, window.right, window.bottom - footHeight), window, wide,
			peek = { ratio -> (if (wide) if (m.tablet) 120f else 90f else if (m.tablet) 36f else if (ratio > 1) 14f else 28f).dp.toPx() },
			gap = (if (wide) 16 else 12).dp.toPx(), left = left, right = right,
		),
		strip = if (!showsStrip) null else PhotoStrip(
			ratios, groups, groups.indices.map { i -> years.firstOrNull { it.first == i }?.second?.size?.width?.toFloat() ?: 0f },
			thumb, density, stripArea.width, if (wide) 0f else left, right,
		),
		stripArea = stripArea, years = years, caption = caption, window = window,
	)
}

/** The event, the day and who took it. The credit opens the photo's own page where it has one. */
@Composable
private fun Caption(photo: PersonPhoto, styles: CaptionStyles, ink: Color, soft: Color, link: Color, count: String?, area: Rect, live: Boolean, alpha: () -> Float) {
	val density = LocalDensity.current
	with(density) {
		Column(
			Modifier
				.offset(area.left.toDp(), area.top.toDp())
				.size(area.width.toDp(), area.height.toDp())
				.graphicsLayer { this.alpha = alpha() }
				.testTag("person_caption"),
		) { CaptionLines(photo, styles, ink, soft, link, count, live) }
	}
}

@Composable
private fun CaptionLines(photo: PersonPhoto, styles: CaptionStyles, ink: Color, soft: Color, link: Color, count: String?, live: Boolean) {
	val uri = LocalUriHandler.current
	photo.event?.let { Text(it, style = styles.event, color = ink) }
	date(photo, count)?.let { Text(it, style = styles.line, color = soft) }
	photo.credit?.let { credit ->
		val page = photo.page
		Text(
			credit, style = styles.line, color = if (page != null) link else soft,
			modifier = if (page == null || !live) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Open the photo's page") {
				// No browser on the device leaves the words as they are.
				runCatching { uri.openUri(page) }
			},
		)
	}
}

/** The thumbnails: dragging them moves the photos, a tap goes to one. The current one is larger; nothing is outlined. */
@Composable
private fun Strip(state: PersonGalleryState, frame: GalleryFrame, m: PersonMetrics, around: () -> Float) {
	val strip = frame.strip ?: return
	val density = LocalDensity.current
	val photos = state.photos
	val shownNow by remember(state, frame) {
		derivedStateOf {
			// Only what can be seen, and a little past it, holds a picture.
			val reach = (frame.stripArea.width / strip.step).toInt() + 4
			(state.current - reach).coerceAtLeast(0)..(state.current + reach).coerceAtMost(state.photos.lastIndex)
		}
	}
	val pictures = shownNow.map { i -> key(photos[i].id) { i to with(density) { rememberPicture(photos[i].thumb, THUMB.dp.roundToPx(), THUMB.dp.roundToPx()) } } }
	val path = remember { Path() }
	val fill = lucent.trackOff
	val soft = lucent.ink2
	val accent = lucent.accentText
	val groups = remember(photos) { yearGroups(photos) }
	with(density) {
		Canvas(
			Modifier
				.offset(frame.stripArea.left.toDp(), frame.stripArea.top.toDp())
				.size(frame.stripArea.width.toDp(), frame.stripArea.height.toDp())
				.graphicsLayer { alpha = around(); clip = true }
				.testTag("person_strip")
				.then(if (state.open && !state.isFull) Modifier.pointerInput(state, strip) { stripGestures(state, strip) } else Modifier),
		) {
			strip.lay(state.at.value)
			val high = (if (m.tablet) 72 else if (m.sideways) 44 else 60).dp.toPx()
			for ((i, picture) in pictures) {
				val rect = Rect(Offset(strip.x[i], (high - strip.tall[i]) / 2), Size(strip.width[i], strip.tall[i]))
				if (rect.right <= 0f || rect.left >= size.width) continue
				portrait(rect, 8.dp.toPx(), null, 0f, path) {
					if (picture.painter == null) drawRect(fill, rect.topLeft, rect.size)
					picture.draw(this, rect, focusOf(photos[i]))
				}
			}
			val group = groups.indexOfLast { it <= state.current }
			for ((i, year) in frame.years) {
				drawText(year, if (i == group) accent else soft, Offset(strip.labelX[i], high + 4.dp.toPx()))
			}
		}
	}
}

private fun focusOf(photo: PersonPhoto): Focus =
	photo.face?.let { Focus((it.x + it.width / 2).toFloat(), (it.y + it.height / 2).toFloat(), isFace = true) } ?: Focus.Top

/** A full screen photo's words, over its foot; a tap puts them and Close away and brings them back. */
@Composable
private fun FullWords(state: PersonGalleryState, frame: GalleryFrame, photo: PersonPhoto, styles: CaptionStyles, m: PersonMetrics) {
	val shown = animateFloatAsState(if (state.wordsShown) 1f else 0f, tween(WORDS_FADE_MS), label = "words")
	if (!state.isFull) return
	val live by remember { derivedStateOf { shown.value > 0f } }
	if (!live || photo.event == null && photo.date == null && photo.credit == null) return
	val foot = frame.stage.full(state.current, state.current.toFloat()).bottom
	val over = with(LocalDensity.current) { foot > frame.window.bottom - 160.dp.toPx() }
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
		Column(
			Modifier
				.fillMaxWidth()
				.graphicsLayer { alpha = shown.value * smooth(state.full.value) * smooth(state.grow.value) * (1 - pulled(state, frame)) * betweenPhotos(state) }
				.then(if (over) Modifier.background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.73f), 1f to Color.Black.copy(alpha = 0.87f))) else Modifier)
				.padding(start = m.left.dp, end = m.right.dp, top = 48.dp, bottom = (m.safe.bottom + 16f).dp),
		) { CaptionLines(photo, styles, PlayerInk.ink, PlayerInk.ink2, PlayerInk.ink, null, state.open && state.wordsShown) }
	}
}

@Composable
private fun CloseButton(state: PersonGalleryState, m: PersonMetrics, around: () -> Float) {
	val shown = animateFloatAsState(if (state.wordsShown) 1f else 0f, tween(WORDS_FADE_MS), label = "close")
	val isFull = state.isFull
	if (isFull && !state.wordsShown && shown.value == 0f) return
	val over = isFull || !m.tablet && m.sideways
	Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
		IconButton(
			onClick = state::back, enabled = state.open,
			colors = IconButtonDefaults.iconButtonColors(
				containerColor = if (over) PlayerInk.chip else lucent.glassRaised, contentColor = if (over) PlayerInk.ink else lucent.ink,
				disabledContainerColor = if (over) PlayerInk.chip else lucent.glassRaised, disabledContentColor = if (over) PlayerInk.ink else lucent.ink,
			),
			modifier = Modifier
				.padding(top = (m.safe.top + 4f).dp, end = m.right.dp)
				.size(48.dp)
				.graphicsLayer { alpha = if (isFull) shown.value * smooth((state.grow.value - 0.55f) / 0.45f) else around() },
		) { Icon(painterResource(R.drawable.ic_close), contentDescription = "Close") }
	}
}

/** Follows a finger from its first touch until every finger is up. */
private suspend fun PointerInputScope.galleryGestures(state: PersonGalleryState, frame: () -> GalleryFrame) {
	var lastTap = 0L
	var lastPoint = Offset.Zero
	var single: Job? = null
	coroutineScope {
		awaitEachGesture {
			val down = awaitFirstDown()
			val pace = VelocityTracker().apply { addPointerInputChange(down) }
			val slop = viewConfiguration.touchSlop
			val from = state.at.value
			var moved = Offset.Zero
			var way: Way? = null
			while (true) {
				val event = awaitPointerEvent()
				val fingers = event.changes.filter { it.pressed }
				if (fingers.size > 1 && state.isFull) way = Way.Zoom
				if (way == Way.Zoom && fingers.isNotEmpty()) {
					val pan = event.calculatePan()
					val centre = event.calculateCentroid(useCurrent = false)
					zoomBy(state, frame(), event.calculateZoom(), if (centre == Offset.Unspecified) frame().window.center else centre, pan)
					event.changes.forEach { it.consume() }
					continue
				}
				val finger: PointerInputChange = event.changes.firstOrNull { it.id == down.id } ?: break
				if (finger.isConsumed) return@awaitEachGesture
				pace.addPointerInputChange(finger)
				moved += finger.positionChange()
				if (way == null && moved.getDistance() > slop) {
					way = if (state.zoom.value > 1f) Way.Zoom else if (abs(moved.x) > abs(moved.y)) Way.Along else Way.Away
					single?.cancel()
				}
				when (way) {
					Way.Along -> if (state.photos.size > 1) {
						val i = from.toInt()
						val step = if (state.isFull) frame().window.width else frame().stage.step(if (moved.x > 0 && from == i.toFloat()) i - 1 else i)
						val to = from - moved.x / step
						// Past either end the row gives a little and comes back.
						val last = state.photos.lastIndex.toFloat()
						state.at.set(if (to < 0f) to * 0.15f else if (to > last) last + (to - last) * 0.15f else to)
					}
					Way.Away -> {
						state.pullX.set(moved.x)
						state.pullY.set(if (moved.y > 0f) moved.y else moved.y * 0.3f)
					}
					Way.Zoom, null -> Unit
				}
				if (way != null) finger.consume()
				if (!finger.pressed) break
			}
			val speed = pace.calculateVelocity()
			when (way) {
				Way.Along -> {
					val step = if (state.isFull) frame().window.width else frame().stage.step(state.current)
					val target = (state.at.value - speed.x * 0.12f / step).roundToInt()
					val start = from.roundToInt()
					state.go(target.coerceIn(start - 1, start + 1), -speed.x / step)
				}
				Way.Away -> if (moved.y > PULL.dp.toPx() || moved.y > slop && speed.y > FLICK.dp.toPx()) state.back() else state.release()
				Way.Zoom -> settleZoom(state, frame())
				null -> {
					val time = currentEventTime()
					if (!state.isFull) {
						val index = state.photos.indices.firstOrNull { frame().stage.place(it, state.at.value).contains(down.position) }
						if (index == state.current) state.goFull() else if (index != null) state.go(index)
					} else if (time - lastTap < viewConfiguration.doubleTapTimeoutMillis && (down.position - lastPoint).getDistance() < 48.dp.toPx()) {
						single?.cancel()
						lastTap = 0L
						doubleTap(state, frame(), down.position)
					} else {
						lastTap = time
						lastPoint = down.position
						single = launch {
							delay(viewConfiguration.doubleTapTimeoutMillis)
							state.wordsShown = !state.wordsShown
						}
					}
				}
			}
		}
	}
}

/** Which way a finger went first: along the photos, off the screen, or over a zoomed one. */
private enum class Way { Along, Away, Zoom }

private fun AwaitPointerEventScope.currentEventTime(): Long = currentEvent.changes.firstOrNull()?.uptimeMillis ?: 0L

private fun zoomBy(state: PersonGalleryState, frame: GalleryFrame, by: Float, centre: Offset, pan: Offset) {
	val before = state.zoom.value
	val zoom = (before * by).coerceIn(PULLED_SCALE, MAX_ZOOM)
	val change = zoom / before
	val about = centre - frame.window.center
	state.zoom.set(zoom)
	state.panX.set(about.x + (state.panX.value - about.x) * change + pan.x)
	state.panY.set(about.y + (state.panY.value - about.y) * change + pan.y)
}

/** After the fingers: never smaller than the screen, and no emptiness beside a photo that could fill it. */
private fun settleZoom(state: PersonGalleryState, frame: GalleryFrame) {
	if (state.zoom.value <= 1.02f) state.release()
	else aim(state, frame, state.zoom.value, Offset(state.panX.value, state.panY.value))
}

private fun aim(state: PersonGalleryState, frame: GalleryFrame, zoom: Float, pan: Offset) {
	val photo = frame.stage.full(state.current, state.current.toFloat())
	val roomX = max(0f, (photo.width * zoom - frame.window.width) / 2)
	val roomY = max(0f, (photo.height * zoom - frame.window.height) / 2)
	state.zoomTo(zoom, pan.x.coerceIn(-roomX, roomX), pan.y.coerceIn(-roomY, roomY))
}

private fun doubleTap(state: PersonGalleryState, frame: GalleryFrame, point: Offset) {
	if (state.zoom.value > 1.02f) state.release()
	else aim(state, frame, TAP_ZOOM, (frame.window.center - point) * (TAP_ZOOM - 1))
}

private suspend fun PointerInputScope.stripGestures(state: PersonGalleryState, strip: PhotoStrip) = awaitEachGesture {
	val down = awaitFirstDown()
	down.consume()
	val pace = VelocityTracker().apply { addPointerInputChange(down) }
	val from = state.at.value
	var moved = 0f
	var dragging = false
	while (true) {
		val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
		pace.addPointerInputChange(finger)
		moved += finger.positionChange().x
		if (!dragging && abs(moved) > viewConfiguration.touchSlop) dragging = true
		if (dragging) state.at.set((from - moved / strip.step).coerceIn(0f, state.photos.lastIndex.toFloat()))
		finger.consume()
		if (!finger.pressed) break
	}
	if (!dragging) {
		state.go(strip.at(down.position.x))
	} else {
		// A flick runs on through several photos and stops on one.
		val speed = -pace.calculateVelocity().x / strip.step
		val end = FloatExponentialDecaySpec(frictionMultiplier = 2f).getTargetValue(state.at.value, speed)
		state.go(end.roundToInt(), speed)
	}
}
