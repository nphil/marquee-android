package com.nphil.marquee.ui.shell

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.PlexHomeUser
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagCategory
import com.nphil.marquee.ui.components.Avatar
import com.nphil.marquee.ui.components.ResizeHandle
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent
import kotlin.math.roundToInt

/** One place the sidebar can go. [icon] is drawn when it is not selected and [selectedIcon] when it is. */
@Immutable
class SidebarDestination(
	val key: String,
	val label: String,
	@DrawableRes val icon: Int,
	@DrawableRes val selectedIcon: Int,
)

/**
 * The tablet's navigation sidebar: a rail with a name under each icon, which opens into icons with the names beside
 * them. The Marquee mark at the top opens and closes it, and a handle on its trailing edge drags it to any width from
 * the icons alone up to a limit. [sizing] holds the width; [onResize] says that the person chose another.
 *
 * Place it as the first child of a full-size Row with the content beside it. It draws under the system bars and
 * applies the start, top and bottom bar and cutout insets itself, so give it none and keep those insets off the
 * content's start edge. Its width is [sizing]'s, plus the start inset.
 *
 * [destinations] scroll; Settings stays pinned to the bottom, with the connected display's remote and the phone link
 * above it. [selected] is a [SidebarDestination.key] or [SETTINGS_KEY].
 */
@Composable
fun MarqueeSidebar(
	destinations: List<SidebarDestination>,
	selected: String,
	onSelect: (String) -> Unit,
	sizing: SidebarSize,
	onResize: () -> Unit,
	settingsProfile: PlexHomeUser?,
	modifier: Modifier = Modifier,
	bigScreen: BigScreenEntry? = null,
	onLink: (() -> Unit)? = null,
	linkLabel: String = "Control phone",
	remoteButton: (@Composable () -> Unit)? = null,
) {
	val theme = lucent
	val scope = rememberCoroutineScope()
	val metrics = LocalShellMetrics.current
	val density = LocalDensity.current.density
	DisposableEffect(metrics, sizing) {
		metrics.attach(sizing)
		onDispose { metrics.detach(sizing) }
	}
	// Read only in layout and draw below, so a toggle or a drag never recomposes the items. The width starts at its
	// rest, so a restored sidebar does not animate on its first frame.
	val labels = remember(sizing) { SidebarLabels(sizing) }
	val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
		.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
	val toggle = {
		sizing.toggle(scope)
		onResize()
	}

	Box(
		modifier
			.testTag(SidebarTags.Root)
			.fillMaxHeight()
			.background(theme.sheet)
			.drawBehind {
				val edge = 1.dp.toPx()
				val x = if (layoutDirection == LayoutDirection.Ltr) size.width - edge else 0f
				drawRect(theme.edge, Offset(x, 0f), size.copy(width = edge))
			}
			// Outside the width, so the insets add to it and the icons keep their place while it moves.
			.windowInsetsPadding(insets)
			.layout { measurable, constraints ->
				val w = constraints.constrainWidth(sizing.width.dp.roundToPx())
				val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
				layout(w, placeable.height) { placeable.place(0, 0) }
			},
	) {
		Column(Modifier.fillMaxSize().padding(horizontal = Space.s3, vertical = Space.inset)) {
			SidebarBrand(sizing.expanded, toggle, labels)
			Spacer(Modifier.height(Space.s4))
			Column(
				Modifier
					.weight(1f)
					.verticalScroll(rememberScrollState())
					.selectableGroup(),
				verticalArrangement = Arrangement.spacedBy(Space.s1),
			) {
				for (destination in destinations) {
					val active = destination.key == selected
					SidebarItem(destination.key, destination.label, active, labels, onSelect) { tint ->
						Icon(
							painterResource(if (active) destination.selectedIcon else destination.icon),
							contentDescription = null,
							modifier = Modifier.size(IconSize),
							tint = tint,
						)
					}
				}
			}
			Spacer(Modifier.height(Space.s2))
			Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
				if (bigScreen != null) {
					SidebarItem("big-screen", bigScreen.label, false, labels, { bigScreen.onClick() }, role = Role.Button) { tint ->
						Icon(painterResource(bigScreen.icon), contentDescription = null, modifier = Modifier.size(IconSize), tint = tint)
					}
				}
				if (onLink != null) {
					SidebarItem("link-remote", linkLabel, false, labels, { onLink() }, role = Role.Button) { tint ->
						Icon(painterResource(R.drawable.ic_smartphone), contentDescription = null, modifier = Modifier.size(IconSize), tint = tint)
					}
				}
				ProfileFoot(settingsProfile, selected == SETTINGS_KEY, labels, onSelect, remoteButton)
			}
		}
		ResizeHandle(
			orientation = Orientation.Horizontal,
			label = "Resize sidebar",
			value = { sizing.width },
			range = { sizing.range },
			onAdjust = { dp ->
				sizing.jumpTo(scope, dp)
				onResize()
			},
			onStart = sizing::dragStarted,
			onDrag = { travelled -> sizing.dragBy(travelled / density) },
			onEnd = { velocity ->
				sizing.released(scope, velocity / density)
				onResize()
				Diag.info(DiagCategory.Ui, "sidebar.resize", "dp" to sizing.open.roundToInt(), "expanded" to sizing.expanded)
			},
			modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(HandleWidth),
		)
	}
}

/** The connected display's remote button, which takes the place of the TV remote's while a display is connected. */
class BigScreenEntry(val label: String, @androidx.annotation.DrawableRes val icon: Int, val onClick: () -> Unit)

/** What the UI tests find the sidebar's parts by. */
internal object SidebarTags {
	const val Root = "sidebar"
	const val Brand = "sidebar-brand"

	fun item(key: String) = "sidebar-item-$key"
}

/**
 * The glyph is about 35 dp wide in it, a little bigger than the icons below, and the slabs still move inside the
 * 48 dp slot.
 */
private val MarkSize = 40.dp

private val IconSize = 24.dp

/** The strip on the sidebar's trailing edge that takes the drag; inside the sidebar, so the page beside it keeps every touch. */
private val HandleWidth = Space.s5

/** How far a label travels in from the start edge while it fades in. */
private val LabelSlide = 8.dp

private const val BrandName = "Marquee"
private const val SettingsLabel = "Settings"

/**
 * The Settings row and, beside it, the TV remote's button. A sidebar wide enough to hold both puts the button at the
 * row's end; a narrower one stacks it directly above the avatar, on the same line. It follows the width as it moves.
 */
@Composable
private fun ProfileFoot(
	profile: PlexHomeUser?, selected: Boolean, labels: SidebarLabels, onSelect: (String) -> Unit, remoteButton: (@Composable () -> Unit)?,
) {
	val inlineMin = with(LocalDensity.current) { InlineMin.roundToPx() }
	Layout(content = {
		SidebarItem(SETTINGS_KEY, SettingsLabel, selected, labels, onSelect) { SettingsAvatar(profile) }
		remoteButton?.invoke()
	}) { measurables, constraints ->
		val row = measurables[0].measure(constraints)
		val button = measurables.getOrNull(1)?.measure(Constraints.fixed(Size.target.roundToPx(), Size.target.roundToPx()))
		val inline = constraints.maxWidth >= inlineMin
		val above = if (button != null && !inline) button.height else 0
		layout(row.width, row.height + above) {
			row.placeRelative(0, above)
			if (button != null) button.placeRelative(if (inline) row.width - button.width else ((row.width - button.width) * labels.under / 2).roundToInt(), if (inline) (row.height - button.height) / 2 else 0)
		}
	}
}

/** The sidebar width from which the remote's button sits in the profile row rather than above it. */
private val InlineMin = 204.dp

@Composable
internal fun SettingsAvatar(profile: PlexHomeUser?) {
	Avatar(profile, size = Space.s7, modifier = Modifier.clearAndSetSemantics { })
}

@Composable
private fun SidebarBrand(expanded: Boolean, onToggle: () -> Unit, labels: SidebarLabels) {
	// Counts the toggles after the first composition for the mark, which must not play on a restored sidebar.
	var toggles by remember { mutableIntStateOf(0) }
	var armed by remember { mutableStateOf(false) }
	LaunchedEffect(expanded) {
		if (armed) {
			toggles++
			// The page beside the sidebar changes width on every frame of the animation; a report should show when.
			Diag.info(DiagCategory.Ui, "sidebar.toggle", "expanded" to expanded)
		} else {
			armed = true
		}
	}

	IconAndNames(
		labels,
		Modifier
			.testTag(SidebarTags.Brand)
			.fillMaxWidth()
			.clip(MaterialTheme.shapes.large)
			.clickable(
				onClickLabel = if (expanded) "Collapse sidebar" else "Expand sidebar",
				role = Role.Button,
				onClick = onToggle,
			)
			.semantics { contentDescription = BrandName },
		beside = { SideLabel(BrandName, MaterialTheme.typography.headlineSmall, lucent.ink) },
	) { MarqueeMark(MarkSize, toggles = toggles, expanding = expanded) }
}

@Composable
private fun SidebarItem(
	key: String,
	label: String,
	selected: Boolean,
	labels: SidebarLabels,
	onSelect: (String) -> Unit,
	role: Role = Role.Tab,
	icon: @Composable (tint: Color) -> Unit,
) {
	val theme = lucent
	val container = MaterialTheme.colorScheme.secondaryContainer
	// The pill fades in place; it is read in draw, so fading it never recomposes the row.
	val pill = animateColorAsState(
		targetValue = if (selected) container else container.copy(alpha = 0f),
		animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
		label = "sidebar-pill",
	)
	val tint = if (selected) theme.ink else theme.ink2

	IconAndNames(
		labels,
		Modifier
			.testTag(SidebarTags.item(key))
			.fillMaxWidth()
			.clip(MaterialTheme.shapes.large)
			.drawBehind { drawRect(pill.value) }
			.then(
				if (role == Role.Tab) Modifier.selectable(selected = selected, role = role) { onSelect(key) }
				else Modifier.clickable(role = role) { onSelect(key) },
			)
			// Both of the names are there at every width, so the row carries the one that is spoken.
			.semantics { contentDescription = label },
		beside = { SideLabel(label, MaterialTheme.typography.labelLarge, tint) },
		under = {
			NameScale {
				Text(
					label,
					style = MaterialTheme.typography.labelMedium,
					color = tint,
					textAlign = TextAlign.Center,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.clearAndSetSemantics { },
				)
			}
		},
	) { icon(tint) }
}

@Composable
private fun SideLabel(text: String, style: TextStyle, color: Color) {
	Text(
		text, style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
		modifier = Modifier.clearAndSetSemantics { },
	)
}

/** How much of the names shows at the sidebar's width now. Read only in layout, so a drag recomposes nothing. */
private class SidebarLabels(private val sizing: SidebarSize) {
	val under: Float get() = sidebarNames(sizing.width)
	val beside: Float get() = sidebarLabels(sizing.width)
}

/**
 * An icon in a 48 dp slot with its name [under] it in the rail and [beside] it once the sidebar is open. The icon moves
 * between the two places as the width does, and the names fade.
 */
@Composable
private fun IconAndNames(
	labels: SidebarLabels,
	modifier: Modifier,
	beside: @Composable () -> Unit,
	under: @Composable () -> Unit = {},
	icon: @Composable () -> Unit,
) {
	Layout(
		contents = listOf({ Box(Modifier.size(Size.target), contentAlignment = Alignment.Center) { icon() } }, beside, under),
		modifier = modifier,
	) { (icons, besides, unders), constraints ->
		val shown = labels.under
		val opened = labels.beside
		val slot = icons.single().measure(Constraints())
		val start = slot.width + Space.s1.roundToPx()
		val side = besides.single().measure(Constraints(maxWidth = (constraints.maxWidth - start).coerceAtLeast(0)))
		// Always as wide as in the rail, so the words do not break differently while the width moves.
		val name = unders.singleOrNull()?.measure(Constraints(maxWidth = (RAIL_DP.dp - Space.s3 * 2).roundToPx()))
		val lift = if (name == null) 0 else (NameLift.roundToPx() * shown).roundToInt()
		val nameTop = slot.height - NameLift.roundToPx() - NameRise.roundToPx()
		val named = if (name == null) slot.height else nameTop + name.height + Space.s2.roundToPx()
		layout(constraints.maxWidth, slot.height + ((named - slot.height) * shown).roundToInt()) {
			slot.placeRelative(((constraints.maxWidth - slot.width) / 2f * shown).roundToInt(), -lift)
			side.placeRelativeWithLayer(start - ((1f - opened) * LabelSlide.toPx()).roundToInt(), (slot.height - side.height) / 2) { alpha = opened }
			name?.placeRelativeWithLayer((constraints.maxWidth - name.width) / 2, nameTop) { alpha = shown }
		}
	}
}

/** How far an icon with a name under it moves up in its slot. */
private val NameLift = 4.dp

/** How far the name reaches into the room under the icon. */
private val NameRise = 8.dp
