package com.nphil.marquee.ui.subtitles

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nphil.marquee.R
import com.nphil.marquee.core.BuiltInSubtitlePreset
import com.nphil.marquee.core.SubtitlePreset
import com.nphil.marquee.core.SubtitleStyle
import com.nphil.marquee.data.SubtitleAnchor
import com.nphil.marquee.data.SubtitleLook
import com.nphil.marquee.ui.components.AppMenu
import com.nphil.marquee.ui.components.MenuEntry
import com.nphil.marquee.ui.player.SubtitleLine
import com.nphil.marquee.ui.theme.Radius
import com.nphil.marquee.ui.theme.Size
import com.nphil.marquee.ui.theme.Space
import com.nphil.marquee.ui.theme.lucent

/** A sample is drawn as on a picture this high and cut to the tile, so it reads and Large Print still looks larger. */
private val SAMPLE_PICTURE = 260.dp
private val TILE_WIDTH = 148.dp

/** From the tile to its ring, and the ring's own width inside that. */
private val RING_OUTSET = 7.dp
private val RING_WIDTH = 3.dp

/** The profile's own presets, newest first: a tap applies one, and a press and hold or its button opens its actions. */
@Composable
internal fun SavedPresetShelf(editor: SubtitleStyleEditor, inset: Dp) {
	val style = editor.style
	Shelf(style.presets.map { it.id }, style.selected.takeIf { style.selection.isSaved }, inset, Modifier.testTag("style.shelf.saved")) {
		items(style.presets.size, key = { style.presets[it].id }) { index ->
			val preset = style.presets[index]
			SavedPresetTile(preset, editor, Modifier.animateItem())
		}
	}
}

@Composable
internal fun BuiltInPresetShelf(presets: List<BuiltInSubtitlePreset>, editor: SubtitleStyleEditor, inset: Dp) {
	val style = editor.style
	val chosen = if (style.selection == SubtitleStyle.Selection.BuiltIn) style.selected else null
	Shelf(presets.map { it.id }, chosen, inset, Modifier.testTag("style.shelf.builtIn")) {
		items(presets.size, key = { presets[it].id }) { index ->
			val preset = presets[index]
			PresetTile(preset.title, preset.look, chosen == preset.id, onClick = { editor.apply(preset) }, modifier = Modifier.testTag("style.preset.${preset.id}"))
		}
	}
}

private val SubtitleStyle.Selection.isSaved get() = this == SubtitleStyle.Selection.Saved || this == SubtitleStyle.Selection.Changed

/** One row of tiles that scrolls sideways, with the tile [chosen] brought into view: a new one comes in left of what is seen. */
@Composable
private fun Shelf(ids: List<String>, chosen: String?, inset: Dp, modifier: Modifier, tiles: LazyListScope.() -> Unit) {
	val place = ids.indexOf(chosen)
	val list = rememberLazyListState(initialFirstVisibleItemIndex = place.coerceAtLeast(0))
	LaunchedEffect(chosen, place) {
		val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == chosen }
		val whole = seen != null && seen.offset >= 0 && seen.offset + seen.size <= list.layoutInfo.viewportEndOffset
		if (place >= 0 && !whole) list.animateScrollToItem(place)
	}
	LazyRow(
		modifier,
		state = list,
		contentPadding = PaddingValues(horizontal = (inset - RING_OUTSET).coerceAtLeast(0.dp)),
		horizontalArrangement = Arrangement.spacedBy(Space.s1),
		content = tiles,
	)
}

@Composable
private fun SavedPresetTile(preset: SubtitlePreset, editor: SubtitleStyleEditor, modifier: Modifier) {
	val style = editor.style
	val used = style.selected == preset.id
	var open by remember { mutableStateOf(false) }
	// The middle of the name's first line, which is shorter than the button beside it.
	val nameLine = Space.s2 + with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() } / 2
	PresetTile(
		preset.name, preset.look,
		selected = used && style.selection.isSaved,
		changed = used && style.selection == SubtitleStyle.Selection.Changed,
		onClick = { editor.apply(preset) },
		onHold = { open = true },
		modifier = modifier.testTag("style.saved"),
	) {
		Box {
			IconButton(onClick = { open = true }, modifier = Modifier.offset(y = nameLine - Size.target / 2).testTag("style.saved.more")) {
				Icon(painterResource(R.drawable.ic_more_horiz), contentDescription = "Options for ${preset.name}", tint = lucent.ink2)
			}
			AppMenu(expanded = open, onDismiss = { open = false }) {
				MenuEntry("Rename", R.drawable.ic_edit, onClick = {
					open = false
					editor.naming = SubtitleNaming(preset.name, preset.id)
				})
				MenuEntry(
					"Update with Current Look", R.drawable.ic_refresh,
					enabled = !(used && style.selection == SubtitleStyle.Selection.Saved),
					onClick = {
						open = false
						editor.update(preset)
					},
				)
				MenuEntry("Delete", R.drawable.ic_delete, onClick = {
					open = false
					editor.delete(preset)
				})
			}
		}
	}
}

/**
 * A preset as a picture 16 by 9 with a word in its look, and its name under it. The chosen one has the ring and check
 * a theme tile has.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetTile(
	name: String,
	look: SubtitleLook,
	selected: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	changed: Boolean = false,
	onHold: (() -> Unit)? = null,
	more: @Composable () -> Unit = {},
) {
	val ring = lucent.focus
	val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.75f)
	val touch = remember { MutableInteractionSource() }
	Column(modifier.width(TILE_WIDTH * scale + RING_OUTSET * 2)) {
		Box(
			Modifier
				.drawBehind {
					if (selected) {
						val half = RING_WIDTH.toPx() / 2
						drawRoundRect(
							ring,
							topLeft = Offset(half, half),
							size = GeometrySize(size.width - 2 * half, size.height - 2 * half),
							cornerRadius = CornerRadius((Radius.control + RING_OUTSET).toPx() - half),
							style = Stroke(RING_WIDTH.toPx()),
						)
					}
				}
				.padding(RING_OUTSET),
		) {
			PresetSample(
				look,
				Modifier
					.clip(RoundedCornerShape(Radius.control))
					.combinedClickable(
						interactionSource = touch,
						indication = ripple(),
						role = Role.RadioButton,
						onLongClickLabel = if (onHold == null) null else "Options",
						onLongClick = onHold,
						onClick = onClick,
					)
					.semantics {
						contentDescription = name
						this.selected = selected
						if (changed) stateDescription = "Changed"
					},
			)
			if (selected) {
				Box(
					Modifier.align(Alignment.TopEnd).padding(Space.s2).size(24.dp).background(lucent.accent, CircleShape),
					contentAlignment = Alignment.Center,
				) {
					Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = lucent.accentInk, modifier = Modifier.size(16.dp))
				}
			}
		}
		Row(Modifier.fillMaxWidth().padding(start = RING_OUTSET + Space.s1), verticalAlignment = Alignment.Top) {
			Column(
				Modifier
					.weight(1f)
					.combinedClickable(interactionSource = touch, indication = null, onLongClick = onHold, onClick = onClick)
					.clearAndSetSemantics {}
					.padding(vertical = Space.s2),
			) {
				Text(name, style = MaterialTheme.typography.labelLarge, color = if (selected) lucent.ink else lucent.ink2)
				if (changed) Text("Changed", style = MaterialTheme.typography.labelLarge, color = lucent.accentText)
			}
			more()
		}
	}
}

@Composable
private fun PresetSample(look: SubtitleLook, modifier: Modifier) {
	val picture = with(LocalDensity.current) { SAMPLE_PICTURE.toPx() }
	Box(
		modifier.fillMaxWidth().aspectRatio(16f / 9f).background(SubtitleScene.presets).padding(vertical = Space.s2),
		contentAlignment = if (look.anchor == SubtitleAnchor.Top) Alignment.TopCenter else Alignment.BottomCenter,
	) {
		SubtitleLine("Hello", look, picture, Modifier.wrapContentSize(unbounded = true).clearAndSetSemantics {})
	}
}
