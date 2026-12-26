package com.nphil.marquee.ui.person

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nphil.marquee.AppContainer
import com.nphil.marquee.R
import com.nphil.marquee.core.PersonPage
import com.nphil.marquee.core.PersonSubject
import com.nphil.marquee.core.SeerrTitle
import com.nphil.marquee.ui.Navigator
import com.nphil.marquee.ui.Person
import com.nphil.marquee.ui.browse.ItemPoster
import com.nphil.marquee.ui.browse.rememberTitleMenu
import com.nphil.marquee.ui.components.RetryButton
import com.nphil.marquee.ui.components.pageScroll
import com.nphil.marquee.ui.components.posterHeight
import com.nphil.marquee.ui.detail.initials
import com.nphil.marquee.ui.player.LocalDockRoom
import com.nphil.marquee.ui.requests.SeerrPoster
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private const val FOLD_MS = 260
private val BarFace = 36.dp

/** A performer's page on the back stack. */
@Composable
internal fun PersonScreen(container: AppContainer, route: Person, navigator: Navigator) {
	val holder = viewModel { PersonPageHolder(container, route.subject) }
	PersonPage(
		holder.model, container, onBack = navigator::back, onTitle = navigator::openItem,
		onDiscover = { navigator.openDiscover(it.kind, it.tmdbId) },
	)
}

/**
 * Who someone is, what they are in and their photos. The portrait is one picture all the way: it stands in the page,
 * grows into the first photo of the gallery and comes back. [onTitle] opens a title of the libraries by its key and
 * [onDiscover] one of the others. [awake] is false while Back only has to wake a dimmed screen.
 */
@Composable
internal fun PersonPage(
	model: PersonModel,
	container: AppContainer,
	onBack: () -> Unit,
	onTitle: (String) -> Unit,
	onDiscover: (SeerrTitle) -> Unit,
	modifier: Modifier = Modifier,
	awake: Boolean = true,
) {
	val state by model.state.collectAsStateWithLifecycle()
	val changes by container.changes.state.collectAsStateWithLifecycle()
	val page = state.page
	val density = LocalDensity.current
	val direction = LocalLayoutDirection.current
	val bars = WindowInsets.safeDrawing.asPaddingValues()
	val safe = PersonInsets(
		bars.calculateTopPadding().value, bars.calculateLeftPadding(direction).value, bars.calculateRightPadding(direction).value,
		// The player's bar, while it shows, sits above the navigation bar and takes the room under the page.
		(bars.calculateBottomPadding() + LocalDockRoom.current).value,
	)
	BoxWithConstraints(modifier.fillMaxSize().background(lucent.canvas).semantics { paneTitle = page.name }.testTag("person_page")) {
		val m = PersonMetrics(maxWidth.value, maxHeight.value, safe, density.fontScale)
		val scope = rememberCoroutineScope()
		val scroll = rememberScrollState()
		val portrait = with(density) { rememberPicture(page.portrait, m.portraitWidth.dp.roundToPx(), m.portraitHeight.dp.roundToPx()) }
		val gallery = remember(model) { PersonGalleryState(scope, model::setGalleryOpen) }
		gallery.tablet = m.tablet
		val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
		val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
		val portraitRect = remember {
			{
				val page = root[0]
				val at = place[0]
				if (page != null && at != null && page.isAttached && at.isAttached) page.localBoundingBoxOf(at, clipBounds = false) else Rect.Zero
			}
		}
		// The name's foot in the page, in pixels: once it is under the bar, the bar carries it.
		var nameFoot by remember { mutableIntStateOf(Int.MAX_VALUE) }
		val barHeight = with(density) { (m.safe.top + BAR).dp.toPx() }
		val rolled by remember(barHeight) { derivedStateOf { scroll.value > nameFoot - barHeight } }
		StatusIcons(light = gallery.isFull || m.stacked && !rolled && !gallery.visible)
		Box(Modifier.fillMaxSize().onGloballyPositioned { root[0] = it }) {
			PersonBody(
				page.copy(library = changes.shown(page.library)), state.failed, m, scroll, portrait, gallery, awake, model.expectsStory,
				onPlaced = { place[0] = it }, onName = { nameFoot = it }, onOpen = { gallery.show(page, portrait) },
				onTitle = onTitle, onDiscover = onDiscover, onRetry = model::reload,
			)
			PersonBar(page.name, portrait, rolled, m, onBack)
			PersonGallery(gallery, page.name, portrait, portraitRect, m, awake)
		}
	}
}

/** The bar's height under the status bar. */
private const val BAR = 56f

/** Dark or light clock and battery for what stands behind them: a portrait and a black screen need light ones on any theme. */
@Composable
private fun StatusIcons(light: Boolean) {
	val window = LocalActivity.current?.window ?: return
	val view = LocalView.current
	DisposableEffect(window) {
		// Until Android 15 the bar has a colour of its own, which would cut the portrait's top off.
		@Suppress("DEPRECATION")
		val before = window.statusBarColor
		@Suppress("DEPRECATION")
		window.statusBarColor = Color.Transparent.toArgb()
		onDispose {
			@Suppress("DEPRECATION")
			window.statusBarColor = before
		}
	}
	if (light) DisposableEffect(window, view) {
		val bars = WindowCompat.getInsetsController(window, view)
		val before = bars.isAppearanceLightStatusBars
		bars.isAppearanceLightStatusBars = false
		onDispose { bars.isAppearanceLightStatusBars = before }
	}
}

/** Back, and once the name has gone under it, the name with a small round portrait. */
@Composable
private fun PersonBar(name: String, portrait: Picture, rolled: Boolean, m: PersonMetrics, onBack: () -> Unit) {
	val shown by animateFloatAsState(if (rolled) 1f else 0f, tween(150), label = "bar")
	val canvas = lucent.canvas
	Row(
		Modifier
			.fillMaxWidth()
			.background(canvas.copy(alpha = shown))
			.padding(top = m.safe.top.dp, start = (m.left - 12f).coerceAtLeast(4f).dp, end = m.right.dp)
			.height(BAR.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		// White over an upright phone's portrait, whose top is darkened for it.
		val ink = if (m.stacked && !rolled) Color.White else lucent.ink
		IconButton(onClick = onBack, colors = IconButtonDefaults.iconButtonColors(contentColor = ink), modifier = Modifier.size(Size.target)) {
			Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
		}
		if (shown > 0f) Row(
			Modifier.graphicsLayer { alpha = shown }.clearAndSetSemantics {},
			verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
		) {
			PictureBox(portrait, Focus.Portrait, Modifier.size(BarFace).clip(CircleShape).background(lucent.trackOff))
			Text(name, style = MaterialTheme.typography.titleMedium, color = lucent.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
private fun PersonBody(
	page: PersonPage,
	failed: Boolean,
	m: PersonMetrics,
	scroll: ScrollState,
	portrait: Picture,
	gallery: PersonGalleryState,
	awake: Boolean,
	expectsStory: Boolean,
	onPlaced: (LayoutCoordinates) -> Unit,
	onName: (Int) -> Unit,
	onOpen: () -> Unit,
	onTitle: (String) -> Unit,
	onDiscover: (SeerrTitle) -> Unit,
	onRetry: () -> Unit,
) {
	val density = LocalDensity.current
	val scope = rememberCoroutineScope()
	val measurer = rememberTextMeasurer()
	var open by rememberSaveable { mutableStateOf(false) }
	val fold = remember { Animatable(if (open) 1f else 0f) }
	LaunchedEffect(open) { fold.animateTo(if (open) 1f else 0f, tween(FOLD_MS, easing = FastOutSlowInEasing)) }
	fun toggle() {
		open = !open
		// Folded from its end, the text would leave the page looking at the rows below it.
		if (!open) scope.launch { scroll.animateScrollTo(0, tween(FOLD_MS, easing = FastOutSlowInEasing)) }
	}
	BackHandler(enabled = open && awake && !gallery.visible) { toggle() }

	var headHeight by remember { mutableIntStateOf(0) }
	val story = page.biography
	val textStyle = MaterialTheme.typography.bodyLarge
	val sourceStyle = MaterialTheme.typography.labelMedium
	val limit = (560f * density.fontScale.coerceAtMost(1.5f)).coerceAtMost(m.textWidth - CHEVRON)
	val biography = remember(story, page.biographySource, m, textStyle, headHeight, density) {
		if (story.isEmpty()) null else with(density) {
			BiographyText(
				measurer, textStyle, sourceStyle, story, page.biographySource, m.previewLines,
				narrow = limit.dp.roundToPx(), wide = (m.width - m.left - m.right).dp.roundToPx(),
				above = if (m.stacked) 0 else m.textTop.dp.roundToPx() + headHeight + Space.s3.roundToPx(),
				portrait = m.portraitHeight.dp.roundToPx(), limit = m.portraitLimit.dp.roundToPx(), flows = m.tablet && !m.sideways,
			)
		}
	}
	val many = page.photos.size > 1
	val foot = m.safe.bottom + 32f
	val settled = remember { Animatable(-1f) }
	val aim = remember { mutableFloatStateOf(-1f) }
	LaunchedEffect(m.width, m.height) {
		settled.snapTo(-1f)
	}
	LaunchedEffect(aim.floatValue) {
		val to = aim.floatValue
		if (to < 0f) return@LaunchedEffect
		if (settled.value < 0f) settled.snapTo(to) else settled.animateTo(to, tween(FOLD_MS, easing = FastOutSlowInEasing))
	}
	Box(Modifier.fillMaxSize().pageScroll(scroll, top = (m.safe.top + BAR).dp, bottom = m.safe.bottom.dp).verticalScroll(scroll)) {
		Layout(
			modifier = Modifier.fillMaxWidth().padding(bottom = foot.dp),
			content = {
				Portrait(page, portrait, m, gallery, onOpen, Modifier.onGloballyPositioned(onPlaced))
				Column {
					Column(Modifier.width(m.textWidth.dp).onSizeChanged { headHeight = it.height }) {
						Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
							PersonName(page.name, m, Modifier.weight(1f))
							if (m.stacked && many) PhotoCount(page.photos.size, onOpen, Modifier)
						}
						Facts(page, expectsStory && page.isLoading)
					}
					when {
						biography != null -> Biography(
							biography, page.biographySource, textStyle, sourceStyle, fold, open, ::toggle,
							Modifier.padding(top = Space.s3),
						)
						expectsStory && page.isLoading && !failed -> StorySkeleton(textStyle, m.previewLines.coerceAtMost(6), limit.dp)
					}
				}
				Box { if (!m.stacked && many) PhotoCount(page.photos.size, onOpen, Modifier) }
				Shelves(page, failed, m, onTitle, onDiscover, onRetry)
			},
		) { children, constraints ->
			val width = constraints.maxWidth
			val gap = PersonMetrics.SHELF_GAP.dp.roundToPx()
			val text = children[1].measure(Constraints(maxWidth = if (m.stacked) m.textWidth.dp.roundToPx() else biography?.width(m, fold.value, this) ?: m.textWidth.dp.roundToPx()))
			val pill = children[2].measure(Constraints())
			val rows = children.drop(3).map { it.measure(Constraints.fixedWidth(width)) }
			val rowsHeight = rows.sumOf { it.height + gap }
			val portraitWidth = m.portraitWidth.dp.roundToPx()
			if (m.stacked) {
				val still = text.height - (biography?.grown(fold.value) ?: 0)
				val row = rows.firstOrNull()?.height ?: 0
				val target = with(m) { stackedPortrait(still.toDp().value, row.toDp().value) }.dp.toPx()
				aim.floatValue = target
				val tall = (if (settled.value < 0f) target else settled.value).roundToInt()
				val picture = children[0].measure(Constraints.fixed(portraitWidth, tall))
				val textTop = tall - PersonMetrics.PORTRAIT_OVERLAP.dp.roundToPx()
				layout(width, textTop + text.height + rowsHeight) {
					picture.place(0, 0)
					text.place(m.left.dp.roundToPx(), textTop)
					onName(textTop + headHeight)
					var y = textTop + text.height
					for (row in rows) {
						row.place(0, y + gap)
						y += gap + row.height
					}
				}
			} else {
				val rest = m.portraitHeight.dp.roundToPx()
				val tall = biography?.portrait(fold.value) ?: rest
				val picture = children[0].measure(Constraints.fixed(portraitWidth, tall))
				val textTop = m.textTop.dp.roundToPx()
				val block = max(textTop + text.height, rest - m.blockLess.dp.roundToPx())
				layout(width, block + rowsHeight) {
					// Beside a long text the portrait stays while the text passes and leaves with its end.
					val slack = max(0, block - tall)
					val stay = { scroll.value.coerceIn(0, slack).toFloat() }
					picture.placeWithLayer(width - portraitWidth, 0) { translationY = stay() }
					text.place(m.left.dp.roundToPx(), textTop)
					onName(textTop + headHeight)
					pill.placeWithLayer(width - m.right.dp.roundToPx() - pill.width, tall - m.pillRise.dp.roundToPx() - (pill.height - PILL.dp.roundToPx()) / 2) { translationY = stay() }
					var y = block
					for (row in rows) {
						row.place(0, y + gap)
						y += gap + row.height
					}
				}
			}
		}
	}
}

@Composable
private fun Portrait(page: PersonPage, portrait: Picture, m: PersonMetrics, gallery: PersonGalleryState, onOpen: () -> Unit, modifier: Modifier) {
	val fade = if (m.stacked) PortraitFade.Under else PortraitFade.Beside
	val path = remember { Path() }
	val fill = lucent.trackOff
	val count = page.photos.size
	val label = if (count > 1) "$count photos of ${page.name}" else "Photo of ${page.name}"
	val nothing = page.portrait == null || portrait.failed
	// Without a portrait there are still the other photos to open.
	val opens = count > 1 || !nothing
	Box(
		modifier
			.testTag("person_portrait")
			.then(
				if (!opens) Modifier else Modifier
					.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
					.semantics { contentDescription = label; role = Role.Button },
			),
		contentAlignment = Alignment.Center,
	) {
		// While it is in flight the portrait is drawn there, so there are never two of it.
		Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = if (gallery.holdsPortrait) 0f else 1f }) {
			val rect = Rect(Offset.Zero, size)
			portrait(rect, 0f, fade, 1f, path) {
				drawRect(fill)
				portrait.draw(this, rect, Focus.Portrait)
			}
		}
		if (nothing && !(page.portrait == null && page.isLoading)) {
			Text(initials(page.name), style = MaterialTheme.typography.displayMedium, color = lucent.ink2, modifier = Modifier.clearAndSetSemantics {})
		}
	}
}

@Composable
private fun PersonName(name: String, m: PersonMetrics, modifier: Modifier) {
	val base = MaterialTheme.typography.displaySmall
	val size = with(LocalDensity.current) { ((if (m.tablet) 48f else 34f) * m.titleScale).dp.toSp() }
	Text(
		name, color = lucent.ink, modifier = modifier.semantics { heading() },
		style = base.copy(fontSize = size, lineHeight = size * 1.12f, lineBreak = LineBreak.Heading),
	)
}

@Composable
private fun Facts(page: PersonPage, waiting: Boolean) {
	val style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
	if (page.facts.isNotEmpty()) {
		Text(page.facts.joinToString(" · "), style = style, color = lucent.ink2, modifier = Modifier.padding(top = Space.s1))
	} else if (waiting) {
		SkeletonLine(style, 220.dp, Modifier.padding(top = Space.s1))
	}
}

/** The look of the pill's height; its touch height is the button's 48 dp. */
private const val PILL = 36f

/** How many photos there are. The portrait says the same to a screen reader, so this is silent. */
@Composable
private fun PhotoCount(count: Int, onOpen: () -> Unit, modifier: Modifier) {
	val shape = CircleShape
	Row(
		modifier
			.clearAndSetSemantics {}
			.clip(shape)
			.background(lucent.glass)
			.border(1.dp, lucent.edge, shape)
			.clickable(onClick = onOpen)
			.heightIn(min = PILL.dp)
			.padding(horizontal = Space.s3),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(6.dp),
	) {
		Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null, tint = lucent.ink, modifier = Modifier.size(with(LocalDensity.current) { 20.sp.toDp() }))
		Text(
			count.toString(), color = lucent.ink,
			style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
		)
	}
}

/** The width kept for the fold mark beside a preview, its gap included. */
private const val CHEVRON = 36f

/**
 * A biography measured for its place: the preview, the whole text and, on an upright tablet, the point at which the
 * text passes the portrait's foot and takes the full width. All lengths are pixels.
 */
private class BiographyText(
	measurer: TextMeasurer,
	style: TextStyle,
	sourceStyle: TextStyle,
	paragraphs: List<String>,
	source: String,
	val lines: Int,
	val narrow: Int,
	private val wide: Int,
	above: Int,
	private val portrait: Int,
	limit: Int,
	flows: Boolean,
) {
	val preview = paragraphs.joinToString(" ")
	val folds: Boolean

	/** The preview's height; the whole text's when it does not fold. */
	val closed: Int

	/** The paragraphs beside the portrait, and those under it. */
	val beside: List<String>
	val under: List<String>
	val gap: Int
	private val grownPortrait: Int
	val opened: Int

	init {
		val room = Constraints(maxWidth = narrow)
		val short = measurer.measure(preview, style, constraints = room)
		folds = short.lineCount > lines
		val whole = paragraphs.map { measurer.measure(it, style, constraints = room) }
		val line = short.getLineBottom(0)
		gap = (line / 1.45f * 0.7f).roundToInt()
		val credit = if (source.isEmpty()) 0 else measurer.measure(source, sourceStyle, constraints = room).size.height + gap
		val tall = whole.sumOf { it.size.height } + gap * (whole.size - 1) + credit
		grownPortrait = max(portrait, minOf(limit, above + tall))
		val first = mutableListOf<String>()
		val rest = mutableListOf<String>()
		var y = 0
		for ((i, text) in whole.withIndex()) {
			val fits = if (!flows || !folds) text.lineCount else (0 until text.lineCount).count { above + y + text.getLineBottom(it) <= grownPortrait }
			when {
				rest.isNotEmpty() || fits == 0 -> rest += paragraphs[i]
				fits == text.lineCount -> first += paragraphs[i]
				else -> {
					val cut = text.getLineStart(fits)
					first += paragraphs[i].substring(0, cut).trimEnd()
					rest += paragraphs[i].substring(cut)
				}
			}
			y += text.size.height + gap
		}
		beside = first
		under = rest
		val low = if (rest.isEmpty()) 0 else rest.sumOf { measurer.measure(it, style, constraints = Constraints(maxWidth = wide)).size.height + gap }
		opened = if (rest.isEmpty()) tall else first.sumOf { measurer.measure(it, style, constraints = room).size.height + gap } - gap + low + credit
		closed = if (folds) short.getLineBottom(lines - 1).roundToInt() else tall
	}

	fun height(part: Float): Int = if (folds) (closed + (opened - closed) * part).roundToInt() else closed

	fun grown(part: Float): Int = height(part) - closed

	/** The portrait's height beside the text: at rest its own, and with the text open as high as the text lets it be. */
	fun portrait(part: Float): Int = if (folds) (portrait + (grownPortrait - portrait) * part).roundToInt() else portrait

	/** The text's own width, or the page's while some of it stands under the portrait. */
	fun width(m: PersonMetrics, part: Float, density: Density): Int =
		if (part > 0f && under.isNotEmpty()) wide else with(density) { m.textWidth.dp.roundToPx() }
}

/** A short text is whole, with where it comes from. A long one shows its start; a tap anywhere on it, or Back, unfolds and folds it. */
@Composable
private fun Biography(
	text: BiographyText,
	source: String,
	style: TextStyle,
	sourceStyle: TextStyle,
	fold: Animatable<Float, *>,
	open: Boolean,
	onToggle: () -> Unit,
	modifier: Modifier,
) {
	val whole by remember(text) { derivedStateOf { !text.folds || fold.value > 0f } }
	val narrow = with(LocalDensity.current) { text.narrow.toDp() }
	Box(
		modifier
			.fillMaxWidth()
			.testTag("person_biography")
			.then(
				if (!text.folds) Modifier else Modifier
					.heightIn(min = Size.target)
					.clickable(
						interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button,
						onClickLabel = if (open) "Show less" else "Show the whole biography", onClick = onToggle,
					),
			),
	) {
		Column(
			Modifier
				.clipToBounds()
				.layout { measurable, constraints ->
					val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
					layout(placeable.width, if (fold.value >= 1f || !text.folds) placeable.height else text.height(fold.value)) { placeable.place(0, 0) }
				},
			verticalArrangement = Arrangement.spacedBy(with(LocalDensity.current) { text.gap.toDp() }),
		) {
			if (whole) {
				for (part in text.beside) Text(part, style = style, color = lucent.ink, modifier = Modifier.width(narrow))
				for (part in text.under) Text(part, style = style, color = lucent.ink, modifier = Modifier.fillMaxWidth())
				if (source.isNotEmpty()) Text(source, style = sourceStyle, color = lucent.ink2)
			} else {
				Text(text.preview, style = style, color = lucent.ink, maxLines = text.lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(narrow))
			}
		}
		if (text.folds) {
			Box(Modifier.matchParentSize()) {
				Icon(
					painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = lucent.ink2,
					modifier = Modifier
						.align(Alignment.BottomStart)
						.padding(start = narrow + 8.dp)
						.size(28.dp)
						.graphicsLayer { rotationZ = 180f * fold.value },
				)
			}
		}
	}
}

/** The shape of a line of text whose words are on their way. */
@Composable
private fun SkeletonLine(style: TextStyle, width: Dp, modifier: Modifier = Modifier) {
	val height = with(LocalDensity.current) { style.lineHeight.toDp() }
	Box(modifier.height(height), contentAlignment = Alignment.CenterStart) {
		Box(Modifier.width(width).height(height * 0.55f).clip(RoundedCornerShape(6.dp)).background(lucent.trackOff))
	}
}

@Composable
private fun StorySkeleton(style: TextStyle, lines: Int, width: Dp) {
	Column(Modifier.padding(top = Space.s3)) {
		repeat(lines) { SkeletonLine(style, if (it == lines - 1) width * 0.6f else width) }
	}
}

/** The rows of titles, each a child of the page's layout: the first one decides how high an upright phone's portrait is. */
@Composable
private fun Shelves(
	page: PersonPage, failed: Boolean, m: PersonMetrics, onTitle: (String) -> Unit, onDiscover: (SeerrTitle) -> Unit, onRetry: () -> Unit,
) {
	val tile = m.tileWidth.dp
	when {
		page.library.isNotEmpty() -> Shelf(page.libraryHeading, m) {
			items(page.library, key = { it.ratingKey }) { item ->
				ItemPoster(item, tile, onClick = { onTitle(item.ratingKey) }, menu = rememberTitleMenu(item, goTo = onTitle))
			}
		}
		failed || page.libraryFailed -> Column(Modifier.padding(start = m.left.dp, end = m.right.dp), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
			Text("Your server didn't answer, so its titles are missing.", style = MaterialTheme.typography.bodyLarge, color = lucent.ink2)
			RetryButton("Try again", onRetry)
		}
		page.isLoading -> ShelfSkeleton(m)
		page.others.isEmpty() -> Text(
			"${page.name} isn't in any title in your libraries.", style = MaterialTheme.typography.bodyLarge, color = lucent.ink2,
			modifier = Modifier.padding(start = m.left.dp, end = m.right.dp),
		)
	}
	if (page.others.isNotEmpty()) Shelf(page.otherHeading, m) {
		items(page.others, key = { it.id }) { title -> SeerrPoster(title, tile) { onDiscover(title) } }
	}
}

@Composable
private fun Shelf(heading: String, m: PersonMetrics, tiles: LazyListScope.() -> Unit) {
	Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
		Text(
			heading, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = lucent.ink,
			modifier = Modifier.padding(start = m.left.dp, end = m.right.dp).semantics { heading() },
		)
		LazyRow(
			contentPadding = PaddingValues(start = m.left.dp, end = m.right.dp),
			horizontalArrangement = Arrangement.spacedBy(PersonMetrics.TILE_GAP.dp),
			content = tiles,
		)
	}
}

/** The first row before its titles are known, as high as it will be, so the page does not move when they come. */
@Composable
private fun ShelfSkeleton(m: PersonMetrics) {
	val label = MaterialTheme.typography.bodySmall
	Column(Modifier.clearAndSetSemantics { contentDescription = "Loading titles" }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
		SkeletonLine(MaterialTheme.typography.titleMedium, 160.dp, Modifier.padding(start = m.left.dp))
		LazyRow(
			contentPadding = PaddingValues(start = m.left.dp, end = m.right.dp), userScrollEnabled = false,
			horizontalArrangement = Arrangement.spacedBy(PersonMetrics.TILE_GAP.dp),
		) {
			items(count = 9) {
				Column {
					Box(Modifier.size(m.tileWidth.dp, posterHeight(m.tileWidth.dp)).clip(RoundedCornerShape(Radius.tile)).background(lucent.trackOff))
					Spacer(Modifier.height(Space.s1))
					SkeletonLine(label, m.tileWidth.dp * 0.7f)
				}
			}
		}
	}
}

/** The performer page over the paused player. It lives as long as it is on screen; [onBack] goes back to M-Ray. */
@Composable
internal fun PersonOverPlayer(
	subject: PersonSubject,
	container: AppContainer,
	awake: Boolean,
	onBack: () -> Unit,
	onTitle: (String) -> Unit,
	onDiscover: (SeerrTitle) -> Unit,
) {
	val scope = rememberCoroutineScope()
	val model = remember(subject) { PersonModel(container, subject, scope) }
	DisposableEffect(model) { onDispose { model.close() } }
	PersonPage(
		model, container, onBack, onTitle, onDiscover, awake = awake,
		// Touches between the page's parts would otherwise reach the player's gestures.
		modifier = Modifier.pointerInput(Unit) {},
	)
}
