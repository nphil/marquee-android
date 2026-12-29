package com.nphil.marquee.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutBoundsHolder
import androidx.compose.ui.layout.layoutBounds
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nphil.marquee.R
import com.nphil.marquee.core.MRayFace
import com.nphil.marquee.core.MRayInsets
import com.nphil.marquee.core.MRayLayoutRequest
import com.nphil.marquee.core.MRayPerson
import com.nphil.marquee.core.MRayPhase
import com.nphil.marquee.core.MRayPlacement
import com.nphil.marquee.core.MRayRect
import com.nphil.marquee.core.MRaySize
import com.nphil.marquee.core.MRayState
import com.nphil.marquee.core.MRayTagStyle
import com.nphil.marquee.core.MRayTrivia
import com.nphil.marquee.core.PlexItem
import com.nphil.marquee.playback.ScrubPreviews
import com.nphil.marquee.ui.components.PlexArt
import com.nphil.marquee.ui.detail.initials
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import kotlinx.coroutines.delay

/** What M-Ray's part of the paused screen does. */
@Immutable
internal class MRayActions(
	val play: () -> Unit,
	/** The usual controls. */
	val more: () -> Unit,
	val skip: (Int) -> Unit,
	val remaining: () -> Unit,
	val minimise: () -> Unit,
	/** A person was picked, or with null their card closed. */
	val pick: (MRayPerson?) -> Unit,
	/** Where Core puts the names of the state with this number; null once that state has passed. */
	val place: suspend (Int, MRayLayoutRequest) -> MRayPlacement?,
	/** The trivia fact with this number was in view long enough to read. */
	val read: (Int) -> Unit,
	/** What else a person is in on the owner's server. */
	val titlesOf: suspend (MRayPerson) -> List<PlexItem>,
	val openTitle: (String) -> Unit,
	val openPerson: (MRayPerson) -> Unit,
)

private enum class Opened { Cast, Trivia }

/**
 * The paused screen while M-Ray has it: names on the faces, the cast, the trivia, the time bar and Play, which nothing
 * covers. Core says who is there and where each name goes; this lays out and draws. What stands on the picture is in
 * [PlayerInk] like the other controls, and a tap beside it all reaches the picture below. [show] is the show whose
 * episode is on, [captionHeight] the room its subtitles take, and [onCaptions] says how far from the bottom they fit,
 * or null when they do not.
 */
@Composable
internal fun MRayLayer(
	up: Boolean,
	mray: MRayState,
	finding: String,
	person: MRayPerson?,
	show: String?,
	frame: MRayFrame,
	chrome: ChromeState,
	actions: MRayActions,
	scrub: ScrubState,
	previews: ScrubPreviews?,
	captionHeight: Float,
	onCaptions: (Dp?) -> Unit,
) {
	// The last people stay while the layer fades out.
	val last = remember { arrayOf(mray) }
	if (up) last[0] = mray
	val state = last[0]
	val accent = rememberPlayerAccent()
	val density = LocalDensity.current
	val tagged = state.phase == MRayPhase.Ready && state.faces.isNotEmpty()
	val upright = frame.upright
	val window = frame.window

	var opened by remember { mutableStateOf<Opened?>(null) }
	var placed by remember { mutableStateOf<MRayPlacement?>(null) }
	var shownFor by remember { mutableIntStateOf(-1) }
	var cardsHeight by remember { mutableFloatStateOf(0f) }
	var cardHeight by remember { mutableFloatStateOf(0f) }
	var bar by remember { mutableStateOf(Rect.Zero) }
	val people = placed?.castRow?.takeIf { tagged } ?: state.cast

	// The person card: beside the picture when the screen is sideways, up from the bottom when it is upright.
	val cardWidth = if (upright) minOf(window.width, UPRIGHT_CARD) else if (frame.tablet) TABLET_CARD else PHONE_CARD
	val cardLeft = frame.safe.right - Space.s3.value - cardWidth
	val cardOpen = person != null
	val sideCard = cardOpen && !upright

	val rowBottom = window.height - frame.safe.bottom + Space.s2.value
	val rowTop = if (upright) frame.film.bottom + Space.s2.value else window.height - rowBottom - Size.target.value
	// A phone on its side has no height to spare: the cards sit closer to the time bar and leave Play its place.
	val gap = if (frame.tablet) Space.s3 else Space.s2
	val cardsTop = if (cardsHeight > 0f) rowTop - gap.value - cardsHeight else rowTop
	val half = (if (frame.tablet) TABLET_PLAY else PHONE_PLAY) / 2
	val castCard = castCardShape(room = rowTop - gap.value - frame.film.center.y - half - Space.s2.value)
	val play = playCentre(
		frame, half,
		right = if (sideCard) cardLeft else null,
		sheet = if (upright && cardOpen) window.height - cardHeight else null,
		// Whether the cast card is up or not, or Play would move when the names arrive.
		lowest = if (upright) null else rowTop - gap.value - castCard.height - Space.s2.value - half,
	)

	if (!upright) {
		val captionTop = cardsTop - Space.s2.value - captionHeight
		val room = captionHeight > 0f && !cardOpen && captionTop >= play.y + half + Space.s2.value
		val clearance = if (room) (frame.safe.bottom - cardsTop + Space.s2.value).dp else null
		LaunchedEffect(clearance) { onCaptions(clearance) }
	}

	val measurer = rememberTextMeasurer()
	val look = tagLook(frame, density.fontScale)
	val request = if (!tagged) null else MRayLayoutRequest(
		faces = state.faces.map { face ->
			MRayLayoutRequest.Face(
				face.person.id, face.box,
				fullSize = look.size(face.person, firstName = false, measurer, density),
				firstNameSize = look.size(face.person, firstName = true, measurer, density),
			)
		},
		picture = frame.film.wire(),
		screen = MRaySize(window.width.toDouble(), window.height.toDouble()),
		safeArea = if (upright) MRayInsets(frame.film.top.toDouble(), frame.safe.left.toDouble(), (window.height - frame.film.bottom).toDouble(), (window.width - frame.safe.right).toDouble())
		else MRayInsets(frame.safe.top.toDouble(), frame.safe.left.toDouble(), (window.height - frame.safe.bottom).toDouble(), (window.width - frame.safe.right).toDouble()),
		play = Rect(play.x - half, play.y - half, play.x + half, play.y + half).wire(),
		keepOut = if (upright) emptyList() else listOfNotNull(
			Rect(0f, rowTop, window.width, window.height).wire(),
			Rect(0f, cardsTop, window.width, rowTop).takeIf { cardsHeight > 0f }?.wire(),
			Rect(window.width * 0.2f, cardsTop - Space.s2.value - captionHeight, window.width * 0.8f, cardsTop).takeIf { captionHeight > 0f }?.wire(),
		),
		castRow = if (upright) null else Rect(frame.safe.left + Space.s4.value, rowTop - gap.value - castCard.height, frame.safe.right - Space.s4.value, rowTop - gap.value).wire(),
		style = look.style,
	)
	LaunchedEffect(request, state.revision) {
		if (request == null) {
			placed = null
		} else if (!cardOpen) {
			actions.place(state.revision, request)?.let { answer ->
				placed = answer
				// Someone whose face had no room for a name is in the row instead, so the row shows. Once: it can be closed.
				if (!upright && answer.castRow.size > state.cast.size && opened == null && shownFor != state.revision) {
					shownFor = state.revision
					opened = Opened.Cast
				}
			}
		}
	}

	// On a phone's side the first fact opens by itself, once: a tablet has room to show it always, and large text would
	// cover the picture with it.
	var offered by remember { mutableStateOf(false) }
	val offers = !frame.tablet && !upright && density.fontScale < LARGE_TEXT && state.trivia.isNotEmpty()
	LaunchedEffect(offers) {
		if (!offers || offered) return@LaunchedEffect
		offered = true
		if (opened == null) opened = Opened.Trivia
	}

	Box(Modifier.fillMaxSize()) {
		Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((window.height * 0.4f).coerceAtMost(260f).dp).background(PlayerInk.bottomScrim))

		if (tagged) {
			val shown by animateFade(!cardOpen)
			Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }) {
				if (!cardOpen) state.faces.forEach { face -> FaceTarget(face, frame.film) { actions.pick(face.person) } }
				placed?.tags?.forEachIndexed { index, tag ->
					val face = state.faces.find { it.person.id == tag.id } ?: return@forEachIndexed
					Tag(face.person, tag.rect, look, placed?.usesFirstNames == true, index, enabled = !cardOpen) { actions.pick(face.person) }
				}
			}
		}

		if (upright) {
			TitleRow(chrome, actions.minimise, frame)
			PeopleList(state, finding, frame, top = rowTop + Size.target.value + Space.s2.value, covered = cardOpen, actions.read, actions.pick)
		} else {
			Row(
				Modifier
					.align(Alignment.BottomCenter)
					.fillMaxWidth()
					.absolutePadding(
						left = (frame.safe.left + Space.s4.value).dp, right = (window.width - frame.safe.right + Space.s4.value).dp,
						bottom = (window.height - rowTop).dp + gap,
					)
					.onSizeChanged { cardsHeight = it.height / density.density },
				verticalAlignment = Alignment.Bottom,
				horizontalArrangement = Arrangement.spacedBy(Space.s3),
			) {
				val castUp = people.isNotEmpty() && (opened == Opened.Cast || (!tagged && opened != Opened.Trivia))
				val searching = state.phase == MRayPhase.Finding && people.isEmpty()
				val hasTrivia = state.trivia.isNotEmpty()
				when {
					state.phase == MRayPhase.Hidden -> {}
					frame.tablet -> {
						if (castUp) CastCard(state, people, finding, castCard, actions.pick, Modifier.weight(1f))
						else if (searching) FindingChip(finding)
						else if (people.isNotEmpty()) CastPill(people, "Cast · ${people.size}") { opened = Opened.Cast }
						if (!castUp) Spacer(Modifier.weight(1f))
						if (hasTrivia) {
							val covered = sideCard && frame.safe.top + Space.s3.value + cardHeight + Space.s2.value > cardsTop
							val clear by animateFade(!covered)
							TriviaCard(state.trivia, short = true, covered, actions.read, Modifier.width(TRIVIA_CARD.dp).graphicsLayer { alpha = clear })
						}
					}
					sideCard -> {}
					castUp -> CastCard(state, people, finding, castCard, actions.pick, Modifier.weight(1f))
					opened == Opened.Trivia && hasTrivia -> {
						if (state.phase == MRayPhase.Finding) FindingChip(finding)
						Spacer(Modifier.weight(1f))
						// Beside Play, which stays where it is.
						val beside = frame.safe.right - Space.s4.value - (frame.film.center.x + half + Space.s4.value)
						TriviaCard(state.trivia, short = true, covered = false, actions.read, Modifier.widthIn(max = beside.dp))
					}
					searching -> FindingChip(finding)
				}
			}
		}

		if (cardOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { actions.pick(null) }) })
		TimeRow(
			chrome, scrub, accent, actions, onBounds = { bar = it },
			// The bar's touch area is taller than the buttons beside it, which stand at rowTop.
			modifier = Modifier.absoluteOffset(y = rowTop.dp - (BAR_HIT - Size.target) / 2).absolutePadding(
				left = (frame.safe.left + Space.s4.value).dp,
				right = animateDpAsState((if (sideCard) window.width - cardLeft + Space.s4.value else window.width - frame.safe.right + Space.s4.value).dp, glide(), label = "bar end").value,
			),
		) {
			if (!frame.tablet && !upright && !sideCard) {
				if ((tagged || opened == Opened.Trivia) && people.isNotEmpty()) CastPill(people, if (people.size > PILL_HEADS) "+${people.size - PILL_HEADS}" else null) {
					opened = if (opened == Opened.Cast) null else Opened.Cast
				}
				if (state.trivia.isNotEmpty()) GlassButton(
					R.drawable.ic_lightbulb, "Trivia", { opened = if (opened == Opened.Trivia) null else Opened.Trivia },
				)
			}
		}

		PlayDisc(chrome.buffering, accent, play.x.dp, play.y.dp, (half * 2).dp, actions.play)
		if (scrub.active) SeekPreview(scrub, chrome.durationMs, previews, chrome.chapters, bar = { bar })

		val lastPerson = remember { arrayOf(person) }
		if (person != null) lastPerson[0] = person
		AnimatedVisibility(
			visible = cardOpen,
			modifier = if (upright) Modifier.align(Alignment.BottomCenter)
			else Modifier.absoluteOffset(cardLeft.dp, (frame.safe.top + Space.s3.value).dp),
			enter = fadeIn(tween(FADE_IN_MS)) + slideInVertically(glide()) { if (upright) it else with(density) { RISE.roundToPx() } },
			exit = fadeOut(tween(FADE_OUT_MS)),
		) {
			lastPerson[0]?.let { shown ->
				MRayPersonCard(
					person = shown, show = show, frame = frame, titlesOf = actions.titlesOf,
					onClose = { actions.pick(null) }, onTitle = actions.openTitle, onSeeAll = { actions.openPerson(shown) },
					modifier = Modifier
						.width(cardWidth.dp)
						.heightIn(max = (if (upright) window.height * SHEET_PART else frame.safe.height - Space.s6.value).dp)
						.onSizeChanged { cardHeight = it.height / density.density },
				)
			}
		}
	}
}

/**
 * The middle of the picture. A person's card within 16 dp of Play, at [right] or from [sheet] down, moves it to the middle
 * of what is left, and it is never under [lowest].
 */
private fun playCentre(frame: MRayFrame, half: Float, right: Float?, sheet: Float?, lowest: Float?): Offset {
	val film = frame.film
	val gap = half + Space.s4.value
	val middle = film.center
	val left = maxOf(film.left, 0f)
	val top = maxOf(film.top, 0f)
	val y = if (sheet != null && middle.y + gap > sheet) (top + sheet) / 2 else middle.y
	return Offset(
		if (right != null && middle.x + gap > right) maxOf((left + right) / 2, left + half) else middle.x,
		minOf(y, lowest ?: y).coerceAtLeast(half),
	)
}

/** The cast card's height, and whether its heading stands beside the people rather than above them. */
@Immutable
private class CastCardShape(val height: Float, val headingBeside: Boolean)

/** The same all through a pause, so Play can keep clear of the card without waiting for it. [room] is what Play leaves. */
@Composable
private fun castCardShape(room: Float): CastCardShape {
	val measurer = rememberTextMeasurer()
	val density = LocalDensity.current
	val name = nameStyle()
	val character = MaterialTheme.typography.labelMedium
	return remember(name, character, density, room) {
		fun line(style: TextStyle) = measurer.measure("Cast", style, maxLines = 1, density = density).size.height / density.density
		val people = maxOf(Size.target.value, line(name) + line(character))
		val above = Space.s3.value + line(name) + Space.s1.value + people + Space.s2.value
		if (above <= room) CastCardShape(above, false) else CastCardShape(Space.s2.value + people + Space.s2.value, true)
	}
}

/** Glides to its place when a person's card takes the middle of the picture. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayDisc(loading: Boolean, accent: Color, x: Dp, y: Dp, size: Dp, onClick: () -> Unit) {
	val left by animateDpAsState(x - size / 2, glide(), label = "play x")
	val top by animateDpAsState(y - size / 2, glide(), label = "play y")
	GlassDisc("Play", onClick, Modifier.absoluteOffset(left, top), size = size, solid = !loading) {
		if (loading) LoadingIndicator(Modifier.size(size * 0.6f), color = accent)
		else Icon(painterResource(R.drawable.ic_play_arrow), contentDescription = null, tint = PlayerInk.onSolid, modifier = Modifier.size(size * 0.55f))
	}
}

@Composable
private fun TimeRow(
	state: ChromeState, scrub: ScrubState, accent: Color, actions: MRayActions, onBounds: (Rect) -> Unit, modifier: Modifier,
	extra: @Composable () -> Unit,
) {
	val at = if (scrub.active) (scrub.seconds * 1000).toLong() else state.positionMs
	Row(
		modifier.fillMaxWidth().heightIn(min = Size.target),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		Text(clock(at), style = clockStyle(), color = PlayerInk.ink, maxLines = 1)
		SeekBar(state, scrub, accent, actions.skip, onBounds, Modifier.weight(1f))
		TimeToggle(
			if (state.showsRemaining) "\u2212" + clock((state.durationMs - at).coerceAtLeast(0L)) else clock(state.durationMs),
			actions.remaining,
		)
		extra()
		GlassButton(R.drawable.ic_more_horiz, "Controls", actions.more)
	}
}

@Composable
private fun BoxScope.TitleRow(state: ChromeState, onMinimise: () -> Unit, frame: MRayFrame) {
	Row(
		Modifier
			.align(Alignment.TopStart)
			.fillMaxWidth()
			.absolutePadding(left = frame.safe.left.dp, top = frame.safe.top.dp, right = (frame.window.width - frame.safe.right).dp)
			.height((frame.film.top - frame.safe.top).coerceIn(TITLE_ROW_MIN, TITLE_ROW_MAX).dp)
			.padding(horizontal = Space.s3),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		GlassButton(R.drawable.ic_expand_more, "Minimise", onMinimise)
		Column(Modifier.weight(1f)) {
			Text(state.title, style = MaterialTheme.typography.titleMedium, color = PlayerInk.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
			state.subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = PlayerInk.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
		}
	}
}

/** Upright: the people in the scene, the trivia and the rest of the cast, under the picture and its time bar. */
@Composable
private fun PeopleList(
	state: MRayState, finding: String, frame: MRayFrame, top: Float, covered: Boolean, onRead: (Int) -> Unit, onPick: (MRayPerson) -> Unit,
) {
	val left = (frame.safe.left + Space.s4.value).dp
	val right = (frame.window.width - frame.safe.right + Space.s4.value).dp
	val inset = Modifier.absolutePadding(left = left, right = right)
	val viewport = remember { LayoutBoundsHolder() }
	Column(
		Modifier
			.absoluteOffset(y = top.dp)
			.fillMaxWidth()
			.height((frame.window.height - top).coerceAtLeast(0f).dp)
			.layoutBounds(viewport)
			.verticalScroll(rememberScrollState())
			.padding(top = Space.s3, bottom = (frame.window.height - frame.safe.bottom + Space.s4.value).dp),
		verticalArrangement = Arrangement.spacedBy(Space.s4),
	) {
		if (state.faces.isNotEmpty()) Column(inset.arrives(0), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
			Heading("In this scene")
			// Large text on a phone leaves two columns too narrow for a name.
			val columns = if (frame.tablet || LocalDensity.current.fontScale < LARGE_TEXT) 2 else 1
			state.faces.chunked(columns).forEach { pair ->
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
					pair.forEach { PersonRow(it.person, onPick, Modifier.weight(1f), wraps = true) }
					if (pair.size < columns) Spacer(Modifier.weight(1f))
				}
			}
		}
		if (state.trivia.isNotEmpty()) TriviaCard(state.trivia, short = false, covered, onRead, inset.fillMaxWidth().arrives(1), viewport)
		if (state.cast.isNotEmpty()) Column(Modifier.arrives(2), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
			CastHeading(state, finding, inset)
			CastRow(state.cast, onPick, PaddingValues.Absolute(left = left, right = Space.s4))
		} else if (state.phase == MRayPhase.Finding) FindingChip(finding, inset)
	}
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
	Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = PlayerInk.ink, modifier = modifier.semantics { heading() })
}

/** "Cast", with how the search for faces stands beside it while it runs. */
@Composable
private fun CastHeading(state: MRayState, finding: String, modifier: Modifier = Modifier) {
	Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s3)) {
		Heading(state.castName)
		if (state.phase == MRayPhase.Finding) {
			Spacer(Modifier.weight(1f))
			FindingNote(finding)
		}
	}
}

@Composable
private fun FindingNote(finding: String, modifier: Modifier = Modifier) {
	Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
		CircularProgressIndicator(Modifier.size(14.dp), color = PlayerInk.ink2, strokeWidth = 2.dp)
		Text(
			finding, style = MaterialTheme.typography.labelMedium, color = PlayerInk.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
			modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
		)
	}
}

/** The search on its own, while nobody is known yet. */
@Composable
private fun FindingChip(finding: String, modifier: Modifier = Modifier) {
	FindingNote(
		finding,
		modifier
			.arrives(0)
			.clip(CircleShape)
			.background(ON_PICTURE)
			.border(1.dp, PlayerInk.edge, CircleShape)
			.padding(horizontal = Space.s4, vertical = Space.s2),
	)
}

@Composable
private fun CastCard(
	state: MRayState, people: List<MRayPerson>, finding: String, card: CastCardShape, onPick: (MRayPerson) -> Unit, modifier: Modifier,
) {
	val shape = RoundedCornerShape(Radius.card)
	val sheet = modifier.arrives(0).height(card.height.dp).clip(shape).background(ON_PICTURE).border(1.dp, PlayerInk.edge, shape)
	if (card.headingBeside) {
		Row(sheet.padding(horizontal = Space.s4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s4)) {
			Heading(state.castName)
			CastRow(people, onPick, PaddingValues(), Modifier.weight(1f))
			if (state.phase == MRayPhase.Finding) FindingNote(finding)
		}
	} else {
		Column(sheet.padding(top = Space.s3, bottom = Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
			CastHeading(state, finding, Modifier.padding(horizontal = Space.s4))
			CastRow(people, onPick, PaddingValues(horizontal = Space.s4))
		}
	}
}

/** One sideways row, inset only where it starts; its far end fades while there is more. */
@Composable
private fun CastRow(people: List<MRayPerson>, onPick: (MRayPerson) -> Unit, padding: PaddingValues, modifier: Modifier = Modifier) {
	val list = rememberLazyListState()
	LazyRow(
		modifier.fillMaxWidth().fadesAtEnd(list), state = list, contentPadding = padding,
		horizontalArrangement = Arrangement.spacedBy(Space.s5), verticalAlignment = Alignment.CenterVertically,
	) {
		itemsIndexed(people, key = { _, person -> person.id }) { index, person -> PersonRow(person, onPick, Modifier.arrives(index).widthIn(max = 220.dp)) }
	}
}

@Composable
private fun PersonRow(person: MRayPerson, onPick: (MRayPerson) -> Unit, modifier: Modifier = Modifier, wraps: Boolean = false) {
	Row(
		modifier
			.heightIn(min = Size.target)
			.clip(RoundedCornerShape(Radius.control))
			.clickable(role = Role.Button, onClickLabel = OPENS) { onPick(person) }
			.clearAndSetSemantics { contentDescription = person.spoken },
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s3),
	) {
		Headshot(person, 44.dp)
		Column {
			Text(person.name, style = nameStyle(), color = PlayerInk.ink, maxLines = if (wraps) 2 else 1, overflow = TextOverflow.Ellipsis)
			person.character?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = PlayerInk.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
		}
	}
}

/** The first heads of the cast, overlapped, and how many there are. Opens the row. */
@Composable
private fun CastPill(people: List<MRayPerson>, label: String?, onClick: () -> Unit) {
	Row(
		Modifier
			.height(Size.target)
			.clip(CircleShape)
			.background(PlayerInk.glass)
			.border(1.dp, PlayerInk.edge, CircleShape)
			.clickable(role = Role.Button, onClick = onClick)
			.clearAndSetSemantics { contentDescription = "Cast, ${people.size} ${if (people.size == 1) "person" else "people"}" }
			.padding(start = 6.dp, end = if (label == null) 6.dp else Space.s4),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
			people.take(PILL_HEADS).forEach { Headshot(it, 36.dp, Modifier.border(1.5.dp, PlayerInk.card, CircleShape)) }
		}
		if (label != null) Text(label, style = nameStyle(), color = PlayerInk.ink, maxLines = 1)
	}
}

/**
 * One fact with its source cited under it; a tap goes to the next when there are two. A [short] card scrolls past six
 * lines. A fact that was in view for [READING_MS] without a break is reported to [onRead]: not while [covered], nor
 * while most of the card is outside [viewport] (the window when null).
 */
@Composable
private fun TriviaCard(
	trivia: List<MRayTrivia>, short: Boolean, covered: Boolean, onRead: (Int) -> Unit, modifier: Modifier, viewport: LayoutBoundsHolder? = null,
) {
	var index by remember(trivia) { mutableIntStateOf(0) }
	val fact = trivia.getOrNull(index) ?: return
	var onScreen by remember { mutableStateOf(false) }
	val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
	val inView = onScreen && resumed && !covered
	LaunchedEffect(fact, inView) {
		val id = fact.id
		if (!inView || id == null) return@LaunchedEffect
		delay(READING_MS)
		onRead(id)
	}
	val shape = RoundedCornerShape(Radius.row)
	Column(
		modifier
			.onVisibilityChanged(minFractionVisible = READING_PART, viewportBounds = viewport) { onScreen = it }
			.clip(shape)
			.background(ON_PICTURE)
			.border(1.dp, PlayerInk.edge, shape)
			.then(if (trivia.size > 1) Modifier.clickable(role = Role.Button, onClickLabel = "Next trivia") { index = (index + 1) % trivia.size } else Modifier)
			.clearAndSetSemantics {
				contentDescription = (fact.source?.let { "Trivia from $it: " } ?: "Trivia: ") + fact.text
				liveRegion = LiveRegionMode.Polite
			}
			.padding(horizontal = Space.s4, vertical = Space.s3),
		verticalArrangement = Arrangement.spacedBy(Space.s1),
	) {
		val style = MaterialTheme.typography.bodyMedium
		val most = with(LocalDensity.current) { style.lineHeight.toDp() * 6 }
		Text(
			fact.text, style = style, color = PlayerInk.ink,
			modifier = Modifier.fillMaxWidth().then(if (short) Modifier.heightIn(max = most).verticalScroll(key(fact) { rememberScrollState() }) else Modifier),
		)
		if (fact.source != null || trivia.size > 1) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s1)) {
			// Empty for a fact without a source: the dots stay on their line.
			Text(fact.source.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = PlayerInk.ink2, maxLines = 1)
			if (trivia.size > 1) repeat(trivia.size) {
				Box(Modifier.size(5.dp).clip(CircleShape).background(if (it == index) PlayerInk.ink else PlayerInk.ink3))
			}
		}
	}
}

/** The face itself opens the card too. The name beside it already says who it is, so it is not read twice. */
@Composable
private fun FaceTarget(face: MRayFace, film: Rect, onClick: () -> Unit) {
	val box = face.box
	Box(
		Modifier
			.absoluteOffset((film.left + box.x * film.width).toFloat().dp, (film.top + box.y * film.height).toFloat().dp)
			.size((box.width * film.width).toFloat().dp, (box.height * film.height).toFloat().dp)
			.clearAndSetSemantics {}
			.pointerInput(face) { detectTapGestures(onTap = { onClick() }) },
	)
}

@Composable
private fun Tag(person: MRayPerson, at: MRayRect, look: TagLook, firstName: Boolean, index: Int, enabled: Boolean, onClick: () -> Unit) {
	Row(
		Modifier
			.absoluteOffset(at.x.toFloat().dp, at.y.toFloat().dp)
			.arrives(index)
			.size(at.width.toFloat().dp, at.height.toFloat().dp)
			.clip(CircleShape)
			.background(ON_PICTURE)
			.border(1.dp, PlayerInk.edge, CircleShape)
			.clickable(enabled = enabled, role = Role.Button, onClickLabel = OPENS, onClick = onClick)
			.clearAndSetSemantics { contentDescription = person.spoken }
			.padding(start = look.before.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s2),
	) {
		if (look.head > 0f) Headshot(person, look.head.dp)
		Column {
			Text(if (firstName || look.style != MRayTagStyle.Tags) person.firstName else person.name, style = look.name, color = PlayerInk.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (!firstName && look.style == MRayTagStyle.Tags) person.character?.let {
				Text(it, style = look.character, color = PlayerInk.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
	}
}

/** How a tag is drawn on this screen, and so how large it is before Core places it. */
private class TagLook(val style: MRayTagStyle, val head: Float, val before: Float, val after: Float, val name: TextStyle, val character: TextStyle) {
	fun size(person: MRayPerson, firstName: Boolean, measurer: TextMeasurer, density: Density): MRaySize {
		fun measured(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1, density = density).size
		val short = firstName || style != MRayTagStyle.Tags
		val first = measured(if (short) person.firstName else person.name, name)
		val second = if (short) null else person.character?.let { measured(it, character) }
		// One dp over the measured text, or rounding cuts the last letter.
		val text = maxOf(first.width, second?.width ?: 0) / density.density + 1f
		val lines = (first.height + (second?.height ?: 0)) / density.density
		val width = before + (if (head > 0f) head + Space.s2.value else 0f) + text.coerceAtMost(TAG_TEXT) + after
		return MRaySize(width.toDouble(), maxOf(if (head > 0f) head + Space.s2.value else CHIP, lines + 2f).toDouble())
	}
}

@Composable
private fun tagLook(frame: MRayFrame, fontScale: Float): TagLook {
	val type = MaterialTheme.typography
	val semi = nameStyle()
	return remember(type, frame.tablet, frame.upright, fontScale) {
		if (frame.upright && !frame.tablet) {
			TagLook(MRayTagStyle.Chips, 0f, Space.s2.value, Space.s2.value, type.bodySmall.copy(fontWeight = FontWeight.SemiBold), type.bodySmall)
		} else {
			TagLook(
				if (fontScale >= LARGE_TEXT) MRayTagStyle.FirstNames else MRayTagStyle.Tags,
				head = if (frame.tablet) 44f else 32f, before = Space.s1.value, after = 14f,
				name = if (frame.tablet) semi else type.labelMedium.copy(fontWeight = FontWeight.SemiBold),
				character = if (frame.tablet) type.labelMedium else type.bodySmall,
			)
		}
	}
}

/** A round photo, or the initials of someone without one. */
@Composable
internal fun Headshot(person: MRayPerson, size: Dp, modifier: Modifier = Modifier, fill: Color = PlayerInk.trackOff, ink: Color = PlayerInk.ink) {
	Box(modifier.size(size).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
		if (person.photo.isEmpty()) {
			Text(initials(person.name), style = if (size < 44.dp) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
		} else {
			PlexArt(person.photo, size, size, Modifier.clip(CircleShape))
		}
	}
}

@Composable
private fun nameStyle(): TextStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)

private val MRayState.castName: String get() = if (isVoiceCast) "Voice cast" else "Cast"

private val MRayPerson.spoken: String get() = listOfNotNull(name, character).joinToString(", ")

private fun Rect.wire() = MRayRect(left.toDouble(), top.toDouble(), width.toDouble(), height.toDouble())

private fun Modifier.fadesAtEnd(list: LazyListState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
	drawContent()
	if (list.canScrollForward) drawRect(
		Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - 48.dp.toPx(), endX = size.width),
		blendMode = BlendMode.DstIn,
	)
}

/** Fades in and rises 16 dp, each a little after the one before. */
private fun Modifier.arrives(index: Int): Modifier = composed {
	val fade = remember { Animatable(0f) }
	val rise = remember { Animatable(1f) }
	LaunchedEffect(Unit) {
		delay(STAGGER_MS * index.coerceAtMost(5))
		fade.animateTo(1f, tween(FADE_IN_MS, easing = LinearOutSlowInEasing))
	}
	LaunchedEffect(Unit) {
		delay(STAGGER_MS * index.coerceAtMost(5))
		rise.animateTo(0f, glide())
	}
	graphicsLayer {
		alpha = fade.value
		translationY = rise.value * RISE.toPx()
	}
}

@Composable
private fun animateFade(on: Boolean) =
	animateFloatAsState(if (on) 1f else 0f, tween(if (on) FADE_IN_MS else FADE_OUT_MS), label = "fade")

/** Settles without overshoot: a face's name must not swing past the face. */
internal fun <T> glide(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 580f)

private const val OPENS = "Show titles"
private const val PILL_HEADS = 3
private const val TABLET_PLAY = 80f
private const val PHONE_PLAY = 56f
private const val TABLET_CARD = 420f
private const val PHONE_CARD = 360f
private const val UPRIGHT_CARD = 640f
private const val SHEET_PART = 0.85f
private const val TRIVIA_CARD = 360f
private const val READING_MS = 3_000L
private const val READING_PART = 0.8f
private const val TITLE_ROW_MIN = 48f
private const val TITLE_ROW_MAX = 160f
private const val CHIP = 22f
private const val TAG_TEXT = 220f
internal const val LARGE_TEXT = 1.5f
private const val STAGGER_MS = 30L
internal const val FADE_IN_MS = 220
internal const val FADE_OUT_MS = 180
private val RISE = 16.dp

/** The dark sheet a name, the cast or a fact stands on: the picture shows through a little, the text never fights it. */
private val ON_PICTURE = PlayerInk.card.copy(alpha = 0.88f)
